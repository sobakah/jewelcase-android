package io.github.sobakah.jewelcase.mobile.spotify

import android.util.Log
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyOutboxEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity.Companion.LIKED_SONGS
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySync.Companion.toItems
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Where edits and their outbox are kept (Room in the app, a fake in the tests). */
interface EditStore {
    suspend fun playlist(id: String): SpotifyPlaylistEntity?
    suspend fun items(playlistId: String): List<PlaylistItemEntity>
    suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>)
    suspend fun ops(playlistId: String): List<SpotifyOutboxEntity>
    suspend fun queue(op: SpotifyOutboxEntity): Long
    suspend fun updateOp(id: Long, op: String)
    suspend fun deleteOps(ids: List<Long>)
    suspend fun pending(): List<String>

    /** Its songs to be read again at the next sync. */
    suspend fun forgetRead(id: String)
}

class RoomEditStore(private val dao: SpotifyDao) : EditStore {
    override suspend fun playlist(id: String) = dao.playlistNow(id)
    override suspend fun items(playlistId: String) = dao.itemsNow(playlistId)
    override suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) =
        dao.replaceItems(playlist, items)
    override suspend fun ops(playlistId: String) = dao.ops(playlistId)
    override suspend fun queue(op: SpotifyOutboxEntity) = dao.queueOp(op)
    override suspend fun updateOp(id: Long, op: String) = dao.updateOp(id, op)
    override suspend fun deleteOps(ids: List<Long>) = dao.deleteOps(ids)
    override suspend fun pending() = dao.pendingPlaylists()
    override suspend fun forgetRead(id: String) = dao.forgetRead(id)
}

/**
 * Changes to the account's own Spotify playlists (DESIGN.md §5.5; Jewelcase's
 * `app/src/spotify/sync.rs`): each edit changes the stored playlist at once and waits in an
 * outbox; 4 s after the last one the changes go out, one playlist at a time. With changes at a
 * place, the playlist's snapshot is asked first and, when it changed elsewhere, its songs are
 * read and each change placed again by the song it follows. Afterwards the playlist is read back
 * and compared: when it differs, Spotify's version is taken ("changed elsewhere — merged").
 * Offline, 429 and 5xx keep the outbox for later; a change refused (4xx) is applied once more by
 * its songs alone, after the others, and waits in the outbox until Spotify answered that.
 *
 * Liked Songs ([LIKED_SONGS]) go the same way with less: no places, a song only once, the newest
 * first, through Spotify's library instead of a playlist's songs.
 */
class SpotifyEdits(
    private val api: SpotifyApi,
    private val store: EditStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Log.i("JcSpotifyEdits", it) }
) {
    /** A change, as Jewelcase's outbox has it (the same JSON). */
    sealed interface Op {
        /** [uris] at [position] (the end when null), after the song [after]; [sent]: its answer got lost. */
        data class Add(val uris: List<String>, val position: Int?, val after: String?, val sent: Boolean = false) : Op

        /** Every copy of [uris] goes (Spotify's way); the copies to keep come back at [restore]. */
        data class Remove(val uris: List<String>, val restore: List<Pair<String, Int>>) : Op

        /** [length] songs from [start] to before [before] (Spotify's ranges): [uri], to follow [after]. */
        data class Move(val start: Int, val before: Int, val length: Int, val uri: String, val after: String?) : Op

        data class Rename(val name: String) : Op

        /** A new cover: a JPEG as base64, ready to send. */
        data class Cover(val jpeg: String) : Op {
            override fun toString() = "Cover(${jpeg.length} chars)"
        }

        val positional get() = (this is Add && position != null) || (this is Remove && restore.isNotEmpty()) ||
            this is Move

        fun json(): String = when (this) {
            is Add -> JSONObject().put("op", "add").put("uris", JSONArray(uris))
                .put("position", position ?: JSONObject.NULL).put("after", after ?: JSONObject.NULL).put("sent", sent)

            is Remove -> JSONObject().put("op", "remove").put("uris", JSONArray(uris))
                .put("restore", JSONArray(restore.map { (uri, at) -> JSONArray().put(uri).put(at) }))

            is Move -> JSONObject().put("op", "move").put("start", start).put("before", before).put("length", length)
                .put("uri", uri).put("after", after ?: JSONObject.NULL)

            is Rename -> JSONObject().put("op", "rename").put("name", name)

            is Cover -> JSONObject().put("op", "cover").put("jpeg", jpeg)
        }.toString()

        companion object {
            fun of(text: String): Op? = runCatching {
                val json = JSONObject(text)
                fun strings(key: String) = json.getJSONArray(key).let { a -> (0 until a.length()).map(a::getString) }
                fun text(key: String) = if (json.isNull(key)) null else json.optString(key).ifEmpty { null }
                when (json.getString("op")) {
                    "add" -> Add(
                        strings("uris"),
                        if (json.isNull("position")) null else json.getInt("position"),
                        text("after"),
                        json.optBoolean("sent")
                    )

                    "remove" -> Remove(
                        strings("uris"),
                        json.getJSONArray("restore").let { a ->
                            (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getInt(1) } }
                        }
                    )

                    "move" -> Move(
                        json.getInt("start"),
                        json.getInt("before"),
                        json.optInt("length", 1),
                        json.getString("uri"),
                        text("after")
                    )

                    "rename" -> Rename(json.getString("name"))

                    "cover" -> Cover(json.getString("jpeg"))

                    else -> null
                }
            }.getOrNull()
        }
    }

    /** What an edit came to. */
    enum class Edit { Done, Busy, NotFound }

    /** Said to the user (a toast). */
    sealed interface Message {
        val playlist: String

        data class Merged(override val playlist: String) : Message
        data class Refused(override val playlist: String) : Message
    }

    private val editing = Mutex()
    private val sendingLock = Mutex()
    private val _sending = MutableStateFlow<String?>(null)

    /** The playlist whose changes go out now. */
    val sending: StateFlow<String?> = _sending.asStateFlow()
    private val _messages = MutableSharedFlow<Message>(extraBufferCapacity = 8)
    val messages: SharedFlow<Message> = _messages.asSharedFlow()
    private val held = mutableSetOf<String>()

    /** Told after the changes went out (linked playlists take Spotify's version in). */
    var afterSend: suspend () -> Unit = {}

    /** Told after a cover went out: the playlists are read again for Spotify's image. */
    var afterCover: suspend () -> Unit = {}

    @Volatile
    private var covered = false
    private var timer: Job? = null
    private var retry: Job? = null
    private var retryAt = 0L

    // Edits ------------------------------------------------------------------------------------

    /**
     * [songs] at the end of playlist [id]: an addition per [SpotifyApi.MAX_ITEMS] songs, so one
     * that went out only in part is placed again by its own songs.
     */
    suspend fun add(id: String, songs: List<PlaylistItemEntity>): Edit = editAll(id) { slots ->
        val now = clock() / 1000
        if (id == LIKED_SONGS) {
            val new = songs.distinctBy { it.uri }.filter { song -> slots.none { it?.uri == song.uri } }
            slots.addAll(0, new.map { it.copy(playlistId = id, addedAt = now) })
            // The last go out first: what's liked last is on top.
            return@editAll new.chunked(SpotifyApi.MAX_LIBRARY).reversed()
                .map { chunk -> Op.Add(chunk.map { it.uri }, null, null) }
        }
        songs.chunked(SpotifyApi.MAX_ITEMS).map { chunk ->
            val after = slots.lastOrNull { it != null }?.uri
            val at = slots.size
            slots += chunk.map { it.copy(playlistId = id, addedAt = now) }
            Op.Add(chunk.map { it.uri }, at, after)
        }
    }

    /** The song at Spotify's [position]; its other copies stay (they come back on Spotify). */
    suspend fun remove(id: String, position: Int): Edit = edit(id) { slots ->
        val gone = slots.getOrNull(position) ?: return@edit null
        slots.removeAt(position)
        val restore = slots.withIndex().filter { it.value?.uri == gone.uri }.map { gone.uri to it.index }
        Op.Remove(listOf(gone.uri), restore)
    }

    /**
     * The songs at Spotify's [positions], in one edit (all or none waits): a removal per
     * [SpotifyApi.MAX_ITEMS] of their songs, with the copies at other positions put back.
     * [Edit.NotFound] also when none of the positions holds a song any more.
     */
    suspend fun removeAll(id: String, positions: Collection<Int>): Edit {
        var removed = 0
        val edit = editAll(id) { slots ->
            val at = positions.filter { slots.getOrNull(it) != null }.toSet()
            removed = at.size
            val uris = at.map { slots[it]!!.uri }.distinct()
            var gone = at
            uris.chunked(mostOf(id)).map { chunk ->
                // Removed from the last, so the positions before stay where they were.
                val now = gone.filter { slots[it]!!.uri in chunk }.sortedDescending()
                now.forEach { slots.removeAt(it) }
                gone = gone.filterNot { it in now }.map { p -> p - now.count { it < p } }.toSet()
                val restore = slots.withIndex().mapNotNull { (i, item) ->
                    item?.uri?.takeIf { it in chunk }?.let {
                        it to
                            i
                    }
                }
                Op.Remove(chunk, restore)
            }
        }
        return if (edit == Edit.Done && removed == 0) Edit.NotFound else edit
    }

    /** The song at [from] to [to] (Spotify's positions, as the page shows them in its order). */
    suspend fun move(id: String, from: Int, to: Int): Edit = edit(id) { slots ->
        if (from == to) return@edit null
        val song = slots.getOrNull(from) ?: return@edit null
        slots.add(to, slots.removeAt(from))
        val after = slots.subList(0, to).lastOrNull { it != null }?.uri
        Op.Move(from, if (to > from) to + 1 else to, 1, song.uri, after)
    }

    suspend fun rename(id: String, name: String): Edit = edit(id, rename = name) { Op.Rename(name) }

    /**
     * A new cover for playlist [id] ([jpeg]: at most [MAX_COVER_BYTES]); Spotify's image shows
     * after the next read. Never busy: it changes no songs, so it waits for the send under way.
     */
    suspend fun cover(id: String, jpeg: ByteArray): Edit = editing.withLock {
        store.playlist(id) ?: return Edit.NotFound
        val op = Op.Cover(java.util.Base64.getEncoder().encodeToString(jpeg))
        withContext(NonCancellable) {
            store.queue(SpotifyOutboxEntity(playlistId = id, op = op.json(), created = clock()))
        }
        schedule()
        Edit.Done
    }

    /** Its changes waiting are dropped (the playlist is removed from Spotify). */
    suspend fun forget(id: String) = editing.withLock { store.deleteOps(store.ops(id).map { it.id }) }

    /**
     * Playlist [id] as [target] says, in order (a linked local playlist's songs on Spotify,
     * DESIGN.md §5.5): the stored playlist is changed to it at once, step by step, and each step
     * waits in the outbox as a removal, an addition or a move.
     */
    suspend fun follow(id: String, target: List<PlaylistItemEntity>): Edit = editAll(id) { slots ->
        val ops = mutableListOf<Op>()
        val wanted = target.map { it.uri }
        // Copies Spotify has more of than wanted: the last ones go.
        val need = wanted.groupingBy { it }.eachCount().toMutableMap()
        val keep = slots.map { item ->
            item != null &&
                (need[item.uri] ?: 0).let { n -> (n > 0).also { if (it) need[item.uri] = n - 1 } }
        }
        for (i in slots.indices.reversed()) {
            val gone = slots[i] ?: continue
            if (keep[i]) continue
            slots.removeAt(i)
            ops +=
                Op.Remove(
                    listOf(gone.uri),
                    slots.withIndex().filter { it.value?.uri == gone.uri }.map {
                        gone.uri to
                            it.index
                    }
                )
        }
        // Then from the start: each wanted song in its place, moved up from later or added.
        for ((t, item) in target.withIndex()) {
            val songs = slots.withIndex().filter { it.value != null }.map { it.index }
            if (t < songs.size && slots[songs[t]]?.uri == item.uri) continue
            val at = if (t < songs.size) songs[t] else slots.size
            val after = slots.subList(0, at).lastOrNull { it != null }?.uri
            val later = songs.drop(t + 1).firstOrNull { slots[it]?.uri == item.uri }
            if (later != null) {
                slots.add(at, slots.removeAt(later))
                ops += Op.Move(later, at, 1, item.uri, after)
            } else {
                slots.add(at, item.copy(playlistId = id, addedAt = clock() / 1000))
                ops += Op.Add(listOf(item.uri), at, after)
            }
        }
        ops
    }

    /** *Change Order on Spotify*: moves wait until it's done ([on] false), then go together. */
    fun hold(id: String, on: Boolean) {
        synchronized(held) { if (on) held += id else held -= id }
        if (!on) schedule()
    }

    private suspend fun edit(
        id: String,
        rename: String? = null,
        change: (MutableList<PlaylistItemEntity?>) -> Op?
    ): Edit = editAll(id, rename) { slots -> listOfNotNull(change(slots)) }

    private suspend fun editAll(
        id: String,
        rename: String? = null,
        change: (MutableList<PlaylistItemEntity?>) -> List<Op>
    ): Edit = editing.withLock {
        if (_sending.value == id) return Edit.Busy
        val playlist = store.playlist(id) ?: return Edit.NotFound
        val slots = slotsOf(store.items(id))
        val ops = change(slots)
        if (ops.isEmpty()) return Edit.Done
        // The songs shown and the changes waiting go together, also when the caller is gone.
        withContext(NonCancellable) {
            store.replaceItems(
                playlist.copy(name = rename ?: playlist.name, total = slots.count { it != null }),
                slots.mapIndexedNotNull { i, item -> item?.copy(position = i) }
            )
            ops.forEach { store.queue(SpotifyOutboxEntity(playlistId = id, op = it.json(), created = clock())) }
        }
        schedule()
        Edit.Done
    }

    // Sending ----------------------------------------------------------------------------------

    /**
     * The changes go out [FLUSH_DELAY_MS] after the last edit. A send under way isn't cut off
     * (a request Spotify took would be sent again): only the wait before it is.
     */
    fun schedule(delayMs: Long = FLUSH_DELAY_MS) {
        synchronized(this) {
            timer?.cancel()
            timer = scope.launch {
                delay(delayMs)
                withContext(NonCancellable) { flush() }
            }
        }
    }

    /** Sends every playlist's waiting changes (but those held), one playlist at a time. */
    suspend fun flush() {
        sendingLock.withLock {
            // Spotify blocks a kind of request: Liked Songs are another kind than playlists.
            val blocked = mutableSetOf<Boolean>()
            for (id in store.pending()) {
                if (synchronized(held) { id in held } || (id == LIKED_SONGS) in blocked) continue
                when (sendChanges(id)) {
                    Sent.GoOn -> Unit
                    Sent.Wait -> blocked += id == LIKED_SONGS
                    Sent.Stop -> break
                }
            }
        }
        afterSend()
        if (covered) {
            covered = false
            afterCover()
        }
    }

    /** Whether the other playlists' changes go out too: not while Spotify asks to wait, offline or logged out. */
    private enum class Sent { GoOn, Wait, Stop }

    private suspend fun sendChanges(id: String): Sent = withContext(Dispatchers.IO) {
        val rows = store.ops(id)
        if (rows.isEmpty()) return@withContext Sent.GoOn
        val playlist = store.playlist(id)
        if (playlist == null) {
            store.deleteOps(rows.map { it.id })
            return@withContext Sent.GoOn
        }
        _sending.value = id
        try {
            send(playlist, rows)
        } finally {
            _sending.value = null
        }
    }

    private suspend fun send(playlist: SpotifyPlaylistEntity, rows: List<SpotifyOutboxEntity>): Sent {
        val id = playlist.id
        val ops = merged(rows, liked = id == LIKED_SONGS)
        val lost = ops.any { (it.second as? Op.Add)?.sent == true }
        var snapshot: String? = playlist.snapshotId
        var remote: MutableList<String?>? = null
        val refused = mutableListOf<Pair<List<Long>, Op>>()
        try {
            // A song liked twice is there once: nothing to check.
            if (id != LIKED_SONGS && (lost || ops.any { it.second.positional })) {
                val now = api.playlistSnapshot(id)
                // The snapshot of the songs stored (the listing's may be newer than they are).
                if (now != playlist.readSnapshotId || lost) {
                    remote = uriSlots(api.playlistItems(id))
                }
                snapshot = now
            }
            for ((ids, original) in ops) {
                val op = remote?.let { place(original, it) } ?: if (remote == null) original else null
                if (op == null) {
                    store.deleteOps(ids)
                    continue
                }
                try {
                    snapshot = sendOne(id, op, snapshot) ?: snapshot
                    remote?.let { record(op, it) }
                    refused.replaceAll { (ids, earlier) -> ids to settled(earlier, op) }
                    store.deleteOps(ids)
                } catch (e: SpotifyException.Status) {
                    if (e.status >= 500) throw AnswerLost(ids, op, e)
                    log("$id: Spotify refused $op (${e.status} ${e.message})")
                    refused += ids to op
                } catch (e: SpotifyException) {
                    throw e
                } catch (e: IOException) {
                    throw AnswerLost(ids, op, e)
                }
            }
            if (refused.isNotEmpty() && id != LIKED_SONGS) reapply(id, refused)
        } catch (e: AnswerLost) {
            // An addition whose answer got lost may have arrived: marked, checked before it goes again.
            if (e.op is Op.Add) {
                store.updateOp(e.ids.first(), e.op.copy(sent = true).json())
                store.deleteOps(e.ids.drop(1))
            }
            log("$id: no answer (${e.cause}); trying again later")
            retryLater(RETRY_MS)
            return Sent.Stop
        } catch (e: SpotifyException.RateLimited) {
            log("$id: Spotify asks to wait ${e.waitSeconds} s")
            retryLater((e.waitSeconds * 1000).coerceIn(RETRY_MS, MAX_RETRY_MS))
            return Sent.Wait
        } catch (e: SpotifyException.LoggedOut) {
            log("$id: logged out; the changes wait")
            return Sent.Stop
        } catch (e: SpotifyException.Status) {
            if (e.status == 404) {
                // Gone from Spotify (deleted elsewhere): its changes with it; the next sync drops it.
                log("$id: gone from Spotify; its changes dropped")
                store.deleteOps(rows.map { it.id })
                return Sent.GoOn
            }
            // The snapshot or songs couldn't be read: later, and the other playlists go on.
            log("$id: ${e.status} ${e.message}; trying again later")
            retryLater(RETRY_MS)
            return Sent.GoOn
        } catch (e: IOException) {
            log("$id: offline ($e); trying again later")
            retryLater(RETRY_MS)
            return Sent.Stop
        }
        if (refused.isNotEmpty()) {
            store.deleteOps(refused.flatMap { it.first })
            // Spotify's songs may be as before, its snapshot too: read again even if it fails now.
            store.forgetRead(id)
            _messages.tryEmit(Message.Refused(playlist.name))
        }
        if (id == LIKED_SONGS) {
            compareLiked()
            return Sent.GoOn
        }
        // A rename's answer has no snapshot, though the playlist got a new one: asked for.
        compare(id, snapshot.takeIf { ops.none { it.second is Op.Rename || it.second is Op.Cover } })
        return Sent.GoOn
    }

    /**
     * The [refused] changes once more by their songs alone (Jewelcase's `apply_by_uri`). Each
     * leaves the outbox once Spotify took or refused it again; no answer is thrown, as in [send].
     */
    private suspend fun reapply(id: String, refused: List<Pair<List<Long>, Op>>) {
        val remote = try {
            uriSlots(api.playlistItems(id))
        } catch (e: SpotifyException.Status) {
            // The playlist itself is refused: nothing more to try.
            if (e.status >= 500) throw e
            return log("$id: not applied again (${e.status} ${e.message})")
        }
        for ((ids, op) in refused) {
            try {
                applyBySong(id, op, remote)
            } catch (e: SpotifyException.Status) {
                if (e.status >= 500) throw AnswerLost(ids, op, e)
                log("$id: refused again: $op (${e.status} ${e.message})")
            } catch (e: SpotifyException) {
                throw e
            } catch (e: IOException) {
                throw AnswerLost(ids, op, e)
            }
            store.deleteOps(ids)
        }
    }

    /**
     * An [earlier] removal Spotify refused, without the songs that [op] removed since: that took
     * every copy and kept as many as are left here now. The earlier one would put back more.
     */
    private fun settled(earlier: Op, op: Op): Op = if (earlier is Op.Remove && op is Op.Remove) {
        earlier.copy(
            uris = earlier.uris.filter { it !in op.uris },
            restore = earlier.restore.filter { it.first !in op.uris }
        )
    } else {
        earlier
    }

    /** [op] wherever its songs are in [remote]: additions at the end, the order as it is on Spotify. */
    private fun applyBySong(id: String, op: Op, remote: List<String?>) {
        when (op) {
            is Op.Add -> op.uris.filter { it !in remote }.takeIf { it.isNotEmpty() }?.let { api.addItems(id, it, null) }

            // Every copy goes; those to keep come back, also when it was that which was refused.
            is Op.Remove -> for (uri in op.uris.distinct()) {
                val present = remote.count { it == uri }
                val keep = op.restore.count { it.first == uri }
                if (present > keep) api.removeItems(id, listOf(uri), null)
                val left = if (present > keep) 0 else present
                repeat(keep - left) { api.addItems(id, listOf(uri), null) }
            }

            is Op.Rename -> api.renamePlaylist(id, op.name)

            is Op.Move, is Op.Cover -> Unit
        }
    }

    /** Spotify's playlist read back: kept when it is what was sent, else taken (it changed elsewhere). */
    private suspend fun compare(id: String, snapshot: String?) {
        // New changes came meanwhile: they go next, and their read-back decides.
        if (store.ops(id).isNotEmpty()) return
        val playlist = store.playlist(id) ?: return
        // Before the songs: a change in between then has another one, and is read next time.
        val fresh = snapshot ?: runCatching { api.playlistSnapshot(id) }.getOrDefault(playlist.snapshotId)
        val entries = try {
            api.playlistItems(id)
        } catch (e: IOException) {
            log("$id: not read back ($e)")
            return
        }
        val mine = store.items(id).map { it.position to it.uri }
        val theirs = entries.filter { it.song != null }.map { it.position to it.song!!.uri }
        // Spotify's rows also when the songs are the same: they have the ISRC of one added here.
        store.replaceItems(
            playlist.copy(snapshotId = fresh, readSnapshotId = fresh, total = entries.size),
            entries.toItems(id)
        )
        if (mine != theirs) {
            log("$id: changed elsewhere; Spotify's version taken")
            _messages.tryEmit(Message.Merged(playlist.name))
        }
    }

    /**
     * Liked Songs read back: the first page, and the rest only when that has other songs than
     * here. Spotify's order is taken without a word: it alone orders songs liked together.
     */
    private suspend fun compareLiked() {
        if (store.ops(LIKED_SONGS).isNotEmpty()) return
        val playlist = store.playlist(LIKED_SONGS) ?: return
        try {
            val first = api.likedFirstPage()
            val mine = store.items(LIKED_SONGS)
            val (top, rest) = mine.partition { it.position < first.items.size }
            val same = slotsOf(mine).size == first.total &&
                top.map { it.uri }.toSet() == first.items.mapNotNull { it.song?.uri }.toSet()
            val snapshot = SpotifySync.likedSnapshot(first)
            store.replaceItems(
                playlist.copy(snapshotId = snapshot, readSnapshotId = snapshot, total = first.total),
                if (same) {
                    first.items.toItems(LIKED_SONGS) + rest
                } else {
                    (first.items + api.likedRest(first)).toItems(LIKED_SONGS)
                }
            )
        } catch (e: IOException) {
            log("Liked Songs: not read back ($e)")
        }
    }

    /** Sends once more in [delayMs], or sooner when another playlist's changes are due before. */
    private fun retryLater(delayMs: Long) {
        synchronized(this) {
            val now = clock()
            if (retry?.isActive == true && retryAt in now + 1..now + delayMs) return
            retryAt = now + delayMs
            retry?.cancel()
            retry = scope.launch {
                delay(delayMs)
                withContext(NonCancellable) { flush() }
            }
        }
    }

    private class AnswerLost(val ids: List<Long>, val op: Op, cause: Throwable) : Exception(cause)

    /** One change as requests; the new snapshot, if Spotify gave one. */
    private fun sendOne(id: String, op: Op, snapshot: String?): String? = when (op) {
        is Op.Add -> if (id == LIKED_SONGS) liked(op.uris, true) else api.addItems(id, op.uris, op.position)

        is Op.Remove -> if (id == LIKED_SONGS) {
            liked(op.uris, false)
        } else {
            var current = api.removeItems(id, op.uris, snapshot)
            for ((uri, at) in op.restore) current = api.addItems(id, listOf(uri), at)
            current
        }

        is Op.Move -> api.moveItems(id, op.start, op.before, op.length, snapshot)

        is Op.Rename -> {
            api.renamePlaylist(id, op.name)
            null
        }

        is Op.Cover -> {
            api.uploadCover(id, op.jpeg)
            covered = true
            null
        }
    }.takeIf { !it.isNullOrEmpty() }

    private fun liked(uris: List<String>, on: Boolean): String? {
        api.setInLibrary(uris, on)
        return null
    }

    companion object {
        /** The most songs in one change to playlist [id]. */
        private fun mostOf(id: String) = if (id == LIKED_SONGS) SpotifyApi.MAX_LIBRARY else SpotifyApi.MAX_ITEMS

        const val FLUSH_DELAY_MS = 4_000L
        const val RETRY_MS = 60_000L
        const val MAX_RETRY_MS = 6 * 3_600_000L

        /** A cover's JPEG at most (Jewelcase's; Spotify takes 256 KB of base64). */
        const val MAX_COVER_BYTES = 190_000

        /** The stored songs by Spotify's positions; other kinds of rows (gaps) as null. */
        fun slotsOf(items: List<PlaylistItemEntity>): MutableList<PlaylistItemEntity?> {
            val size = (items.maxOfOrNull { it.position } ?: -1) + 1
            return MutableList<PlaylistItemEntity?>(size) { null }.also { slots ->
                items.forEach {
                    slots[it.position] =
                        it
                }
            }
        }

        /** Spotify's rows as URIs by position (null: not a song). */
        fun uriSlots(entries: List<PlaylistEntry>): MutableList<String?> {
            val size = (entries.maxOfOrNull { it.position } ?: -1) + 1
            return MutableList<String?>(size) { null }.also { slots ->
                entries.forEach { slots[it.position] = it.song?.uri }
            }
        }

        /**
         * Additions that follow each other joined (Jewelcase's `merge_adds`): both at the end, or
         * the second just after the first; at most as many songs as a request takes. Of Liked
         * Songs ([liked]) the later ones come first, as they are on top. The outbox rows each
         * stands for.
         */
        fun merged(rows: List<SpotifyOutboxEntity>, liked: Boolean = false): List<Pair<List<Long>, Op>> {
            val most = if (liked) SpotifyApi.MAX_LIBRARY else SpotifyApi.MAX_ITEMS
            val out = mutableListOf<Pair<List<Long>, Op>>()
            for (row in rows) {
                val op = Op.of(row.op) ?: continue
                val last = out.lastOrNull()
                val previous = last?.second as? Op.Add
                if (op is Op.Add && previous != null && !op.sent && !previous.sent &&
                    previous.uris.size + op.uris.size <= most &&
                    (
                        (previous.position == null && op.position == null) ||
                            (previous.position != null && op.position == previous.position + previous.uris.size)
                        )
                ) {
                    out[out.lastIndex] = (last.first + row.id) to
                        previous.copy(uris = if (liked) op.uris + previous.uris else previous.uris + op.uris)
                } else {
                    out += listOf(row.id) to op
                }
            }
            return out
        }

        /**
         * A change placed again on Spotify's songs as they are now ([remote]; Jewelcase's
         * `Op::place`): an addition after the nearest copy of the song it followed, a move to
         * after its song, restores within the list; null when there's nothing left to do.
         */
        fun place(op: Op, remote: List<String?>): Op? = when (op) {
            is Op.Add -> {
                if (op.sent && op.uris.all { it in remote }) {
                    null
                } else {
                    val anchor = op.after?.let { nearest(remote, it, op.position ?: remote.size) }
                    val position = when {
                        anchor != null -> anchor + 1
                        op.position == null -> null
                        else -> op.position.coerceAtMost(remote.size)
                    }
                    op.copy(position = position, sent = false)
                }
            }

            is Op.Remove -> {
                val left = remote.count { it !in op.uris }
                op.copy(restore = op.restore.map { (uri, at) -> uri to at.coerceAtMost(left) })
            }

            is Op.Move -> {
                val from = nearest(remote, op.uri, op.start)
                if (from == null) {
                    null
                } else {
                    val without = remote.toMutableList().apply { removeAt(from) }
                    val to =
                        op.after?.let { a -> nearest(without, a, from)?.plus(1) } ?: if (op.after == null) 0 else null
                    when {
                        to == null -> null
                        to == from -> null
                        else -> op.copy(start = from, before = if (to > from) to + 1 else to)
                    }
                }
            }

            is Op.Rename, is Op.Cover -> op
        }

        /** The index of the copy of [uri] in [list] nearest [near]. */
        private fun nearest(list: List<String?>, uri: String, near: Int): Int? =
            list.withIndex().filter { it.value == uri }.minByOrNull { kotlin.math.abs(it.index - near) }?.index

        /** [remote] as Spotify has it after [op]. */
        fun record(op: Op, remote: MutableList<String?>) {
            when (op) {
                is Op.Add -> remote.addAll((op.position ?: remote.size).coerceIn(0, remote.size), op.uris)

                is Op.Remove -> {
                    remote.removeAll { it in op.uris }
                    op.restore.forEach { (uri, at) -> remote.add(at.coerceIn(0, remote.size), uri) }
                }

                is Op.Move -> {
                    val moved = remote.subList(op.start, op.start + op.length).toList()
                    repeat(op.length) { remote.removeAt(op.start) }
                    remote.addAll(if (op.before > op.start) op.before - op.length else op.before, moved)
                }

                is Op.Rename, is Op.Cover -> Unit
            }
        }
    }
}
