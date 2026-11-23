package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyOutboxEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySync.Companion.toItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Changes to Spotify playlists (DESIGN.md §5.5) against a stand-in Spotify. */
class SpotifyEditsTest {
    private class Memory : EditStore {
        val playlists = mutableMapOf<String, SpotifyPlaylistEntity>()
        val items = mutableMapOf<String, List<PlaylistItemEntity>>()
        val outbox = mutableListOf<SpotifyOutboxEntity>()
        private var nextId = 1L

        override suspend fun playlist(id: String) = playlists[id]
        override suspend fun items(playlistId: String) = items[playlistId].orEmpty().sortedBy { it.position }
        override suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) {
            playlists[playlist.id] = playlist
            this.items[playlist.id] = items
        }
        override suspend fun ops(playlistId: String) = outbox.filter { it.playlistId == playlistId }
        override suspend fun queue(op: SpotifyOutboxEntity) = (nextId++).also { outbox += op.copy(id = it) }
        override suspend fun updateOp(id: Long, op: String) {
            outbox.replaceAll { if (it.id == id) it.copy(op = op) else it }
        }
        override suspend fun deleteOps(ids: List<Long>) {
            outbox.removeAll { it.id in ids }
        }
        override suspend fun pending() = outbox.map { it.playlistId }.distinct()
    }

    private val spotify = FakeSpotify()
    private val api = SpotifyApi(
        object : TokenStore {
            override fun load() = StoredTokens("AT", "RT", Long.MAX_VALUE)
            override fun save(tokens: StoredTokens) = Unit
            override fun clear() = Unit
        },
        SpotifyAuth(accountsBase = spotify.base, apiBase = spotify.base),
        apiBase = spotify.base,
        sleep = {}
    ).apply { clientId = "client" }
    private val store = Memory()
    private val scope = CoroutineScope(Job())
    private val edits = SpotifyEdits(api, store, scope, log = {})

    @After
    fun stop() {
        scope.cancel()
        spotify.close()
    }

    /** Spotify's playlist "p" with [songs], read into the store as the sync would. */
    private fun playlist(vararg songs: String) = runBlocking {
        spotify.playlists += FakeSpotify.playlist("p", "s0")
        spotify.items["p"] = songs.map { FakeSpotify.song(it) }
        val entity = SpotifyPlaylistEntity("p", "Mine", "ME", true, false, "s0", "s0", songs.size, null, false, 0, "me")
        store.replaceItems(entity, api.playlistItems("p").toItems("p"))
    }

    private fun song(id: String) = PlaylistItemEntity(
        "p", 0, "spotify:track:$id", "Song $id", listOf("Artist"), "Album", 200_000, null, null, null, false, true
    )

    private fun mine() = runBlocking { store.items("p").map { it.uri.substringAfterLast(':') } }
    private fun theirs() = spotify.uris("p").map { it.substringAfterLast(':') }

    @Test
    fun editsShowAtOnceAndReachSpotifyTogether() = runBlocking {
        playlist("a", "b", "c")
        edits.add("p", listOf(song("x"), song("y")))
        edits.remove("p", 1)
        edits.move("p", 0, 3)
        edits.rename("p", "Renamed")
        assertEquals(listOf("c", "x", "y", "a"), mine())
        assertEquals("Renamed", store.playlist("p")?.name)
        assertEquals(listOf("a", "b", "c"), theirs())

        edits.flush()
        assertEquals(listOf("c", "x", "y", "a"), theirs())
        assertEquals("Renamed", spotify.playlists.single().getString("name"))
        assertTrue(store.outbox.isEmpty())
        // The read-back matched: the snapshot is the latest, and nothing was said.
        assertEquals(spotify.playlists.single().getString("snapshot_id"), store.playlist("p")?.readSnapshotId)
        assertNull(edits.messages.replayCache.firstOrNull())
    }

    @Test
    fun followingALinkedPlaylistTakesRemovalsMovesAndAdditions() = runBlocking {
        playlist("a", "b", "c", "a")
        edits.follow("p", listOf(song("c"), song("a"), song("x")))
        assertEquals(listOf("c", "a", "x"), mine())
        edits.flush()
        assertEquals(listOf("c", "a", "x"), theirs())
        assertTrue(store.outbox.isEmpty())
        // Already as wanted: nothing to do.
        edits.follow("p", listOf(song("c"), song("a"), song("x")))
        assertTrue(store.outbox.isEmpty())
    }

    @Test
    fun aCoverGoesOutAsBase64AndThePlaylistsAreReadForItsImage() = runBlocking {
        playlist("a")
        var readAgain = false
        edits.afterCover = { readAgain = true }
        edits.cover("p", byteArrayOf(1, 2, 3))
        edits.flush()
        assertEquals("AQID", spotify.covers["p"])
        assertTrue(readAgain)
        assertTrue(store.outbox.isEmpty())
    }

    @Test
    fun removingASongKeepsItsOtherCopies() = runBlocking {
        playlist("a", "b", "a", "c")
        edits.remove("p", 2)
        edits.flush()
        assertEquals(listOf("a", "b", "c"), theirs())
        assertEquals(listOf("a", "b", "c"), mine())
    }

    @Test
    fun aPlaylistChangedElsewhereGetsTheChangesPlacedAndSpotifysVersionWins() = runBlocking {
        playlist("a", "b", "c")
        edits.add("p", listOf(song("x")))
        edits.move("p", 2, 0)
        // Meanwhile on the desktop: z at the start, b gone.
        spotify.changeElsewhere("p", listOf("spotify:track:z", "spotify:track:a", "spotify:track:c"))
        val said = scope.async { withTimeout(5_000) { edits.messages.first() } }
        edits.flush()
        // x after c (the song it followed), c moved to the start.
        assertEquals(listOf("c", "z", "a", "x"), theirs())
        assertEquals(theirs(), mine())
        assertEquals(SpotifyEdits.Message.Merged("Mine"), said.await())
    }

    @Test
    fun anAdditionWhoseAnswerGotLostIsCheckedBeforeItGoesAgain() = runBlocking {
        playlist("a")
        edits.add("p", listOf(song("x")))
        spotify.interruptsFor["/v1/playlists/p/items"] = 500 to null
        edits.flush()
        assertEquals(listOf("a"), theirs())
        assertTrue(SpotifyEdits.Op.of(store.outbox.single().op).let { it is SpotifyEdits.Op.Add && it.sent })

        // It didn't arrive: it goes again, once.
        spotify.interruptsFor.clear()
        edits.flush()
        assertEquals(listOf("a", "x"), theirs())

        // It did arrive (Spotify has it): not sent again.
        edits.add("p", listOf(song("y")))
        spotify.changeElsewhere("p", spotify.uris("p") + "spotify:track:y")
        store.outbox.replaceAll {
            it.copy(op = (SpotifyEdits.Op.of(it.op) as SpotifyEdits.Op.Add).copy(sent = true).json())
        }
        edits.flush()
        assertEquals(listOf("a", "x", "y"), theirs())
        assertTrue(store.outbox.isEmpty())
    }

    @Test
    fun aRefusedChangeIsDroppedAndSaid() = runBlocking {
        playlist("a")
        spotify.refusing += "p"
        edits.add("p", listOf(song("x")))
        val said = scope.async { withTimeout(5_000) { edits.messages.first() } }
        edits.flush()
        assertTrue(store.outbox.isEmpty())
        assertEquals(SpotifyEdits.Message.Refused("Mine"), said.await())
        // Spotify's version is back.
        assertEquals(listOf("a"), mine())
    }

    @Test
    fun aWaitOrNoConnectionKeepsTheChanges() = runBlocking {
        playlist("a")
        edits.add("p", listOf(song("x")))
        spotify.interrupts += 429 to 600L
        edits.flush()
        assertEquals(1, store.outbox.size)
        assertEquals(listOf("a"), theirs())
    }

    @Test
    fun placingAMoveOrAnAdditionOnAChangedList() {
        val remote = listOf("z", "a", "b")
        // After a: at 2.
        assertEquals(
            2,
            (SpotifyEdits.place(SpotifyEdits.Op.Add(listOf("x"), 5, "a"), remote) as SpotifyEdits.Op.Add).position
        )
        // Its song gone: nothing to do.
        assertNull(SpotifyEdits.place(SpotifyEdits.Op.Move(3, 0, 1, "q", null), remote))
        // b to the start: from 2, before 0.
        assertEquals(
            SpotifyEdits.Op.Move(2, 0, 1, "b", null),
            SpotifyEdits.place(SpotifyEdits.Op.Move(1, 0, 1, "b", null), remote)
        )
        // Already in place.
        assertNull(SpotifyEdits.place(SpotifyEdits.Op.Move(0, 2, 1, "a", "z"), remote))
    }

    @Test
    fun theOpsKeepJewelcasesJson() {
        val ops = listOf(
            SpotifyEdits.Op.Add(listOf("u1", "u2"), null, null, sent = true),
            SpotifyEdits.Op.Remove(listOf("u"), listOf("u" to 3)),
            SpotifyEdits.Op.Move(1, 4, 1, "u", "v"),
            SpotifyEdits.Op.Rename("N")
        )
        assertEquals(ops, ops.map { SpotifyEdits.Op.of(it.json()) })
        // As Jewelcase writes them (its `sync.rs`).
        assertEquals(
            SpotifyEdits.Op.Move(1, 4, 1, "u", "v"),
            SpotifyEdits.Op.of("""{"op":"move","start":1,"before":4,"length":1,"uri":"u","after":"v"}""")
        )
        assertEquals(
            SpotifyEdits.Op.Add(listOf("u"), null, null),
            SpotifyEdits.Op.of("""{"op":"add","uris":["u"],"position":null,"after":null,"sent":false}""")
        )
    }
}
