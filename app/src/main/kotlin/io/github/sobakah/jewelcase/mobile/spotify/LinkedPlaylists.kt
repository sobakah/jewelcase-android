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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Local playlists linked with a Spotify playlist (DESIGN.md §5.5, stage 2; Jewelcase's published
 * playlists): *Create on Spotify…* makes the Spotify playlist from a local one, which stays the
 * playlist shown; its songs with a Spotify URI are the Spotify playlist's, in order, the others
 * are only on the phone. An edit here makes Spotify follow ([SpotifyEdits.follow]); a newer
 * version from Spotify (its snapshot changed) is taken in, songs only on the phone kept after the
 * song they followed (Jewelcase's `set_spotify_items`).
 */
class LinkedPlaylists(
    private val local: LocalPlaylistDao,
    private val spotify: SpotifyDao,
    private val api: SpotifyApi,
    private val edits: SpotifyEdits,
    private val versions: SpotifyVersions,
    /** The account's id and name. */
    private val user: suspend () -> Pair<String, String>?,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** A song of the playlist and its Spotify version. */
    data class Found(val itemId: Long, val item: PlaylistItemEntity)

    /** What *Create on Spotify…* would put there: found surely, likely (to tick), and how many aren't on Spotify. */
    data class Plan(val sure: List<Found>, val likely: List<Found>, val missing: Int, val total: Int)

    private val refreshing = Mutex()

    /** Each song's Spotify version (its own URI, else found). Throws [IOException]. */
    suspend fun plan(localId: Long): Plan {
        val items = local.itemsNow(localId)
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
     * Creates the Spotify playlist with [plan]'s sure songs and the likely ones [chosen] (item
     * ids), in the playlist's order, and links the local playlist with it. Throws [IOException].
     */
    suspend fun publish(localId: Long, plan: Plan, chosen: Set<Long>): String = withContext(Dispatchers.IO) {
        val playlist = local.playlistNow(localId) ?: throw IOException("the playlist is gone")
        val (userId, userName) = user() ?: throw SpotifyException.LoggedOut()
        val found = (plan.sure + plan.likely.filter { it.itemId in chosen }).associateBy { it.itemId }
        val order = local.itemsNow(localId).mapNotNull { found[it.id] }
        val (id, created) = api.createPlaylist(playlist.name)
        val snapshot = if (order.isEmpty()) created else api.addItems(id, order.map { it.item.uri }, null)
        val now = clock() / 1000
        order.forEach { local.setItemUri(it.itemId, it.item.uri) }
        spotify.replaceItems(
            SpotifyPlaylistEntity(
                id = id, name = playlist.name, ownerName = userName, owned = true, collaborative = false,
                snapshotId = snapshot, readSnapshotId = snapshot, total = order.size, imageUrl = null,
                itemsHidden = false, position = 0, ownerId = userId
            ),
            order.mapIndexed { i, f -> f.item.copy(playlistId = id, position = i, addedAt = now) }
        )
        local.setLink(localId, id, snapshot)
        Log.i(TAG, "created ${playlist.name} on Spotify: ${order.size} of ${plan.total} songs")
        id
    }

    /** Linked no more (*Stop Syncing With Spotify*): both stay, apart. */
    suspend fun unlink(localId: Long) = local.setLink(localId, null, null)

    /**
     * After an edit here: Spotify follows (its name, and its songs: library songs added since are
     * looked for first, surely found ones going along; the rest stay only on the phone).
     */
    suspend fun localChanged(localId: Long) {
        val playlist = local.playlistNow(localId) ?: return
        val spotifyId = playlist.spotifyId ?: return
        val mirror = spotify.playlistNow(spotifyId) ?: return
        for (item in local.itemsNow(localId)) {
            if (item.spotifyUri != null || item.trackId == null) continue
            val version = try {
                versions.find(item.trackId)
            } catch (e: IOException) {
                Log.w(TAG, "not looked for on Spotify now: $e")
                break
            }
            if (version?.sure == true) local.setItemUri(item.id, version.item.uri)
        }
        if (playlist.name != mirror.name && mirror.ownerId != null) edits.rename(spotifyId, playlist.name)
        edits.follow(
            spotifyId,
            local.itemsNow(localId).mapNotNull { item ->
                item.spotifyUri?.let { item.asSpotify(it) }
            }
        )
    }

    /** Linked playlists whose Spotify playlist has a newer snapshot take it in (no changes waiting). */
    suspend fun refresh() = refreshing.withLock {
        val pending = spotify.pendingPlaylists().toSet()
        for (playlist in local.linked()) {
            val spotifyId = playlist.spotifyId ?: continue
            if (spotifyId in pending) continue
            val mirror = spotify.playlistNow(spotifyId) ?: continue
            val snapshot = mirror.readSnapshotId ?: continue
            if (snapshot == playlist.spotifySnapshot) continue
            take(playlist, mirror, spotify.itemsNow(spotifyId))
            local.setLink(playlist.id, spotifyId, snapshot)
        }
    }

    private suspend fun take(
        playlist: LocalPlaylistEntity,
        mirror: SpotifyPlaylistEntity,
        theirs: List<PlaylistItemEntity>
    ) {
        val mine = local.itemsNow(playlist.id)
        val songs = merged(mine, theirs, clock())
        if (songs.map { it.spotifyUri to it.trackId } != mine.map { it.spotifyUri to it.trackId }) {
            local.replaceSongs(playlist.id, songs)
            local.touch(playlist.id, clock())
            Log.i(TAG, "${playlist.name}: Spotify's newer version taken")
        }
        if (mirror.name != playlist.name) local.rename(playlist.id, mirror.name, clock())
    }

    private fun LocalPlaylistItemEntity.asSpotify(uri: String) = PlaylistItemEntity(
        playlistId = "", position = 0, uri = uri, title = title, artists = artists, album = album,
        durationMs = durationMs, isrc = isrc, imageUrl = imageUrl, addedAt = null, isLocal = false, isPlayable = true
    )

    companion object {
        private const val TAG = "JcLinked"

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
