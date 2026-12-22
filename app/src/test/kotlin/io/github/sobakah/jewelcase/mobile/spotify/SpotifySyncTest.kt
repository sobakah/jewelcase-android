package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity.Companion.LIKED_SONGS
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sync against [FakeSpotify] and an in-memory store: as few requests as possible (DESIGN.md §5.3). */
class SpotifySyncTest {
    private val spotify = FakeSpotify()

    private class MemoryStore : SpotifyStore {
        val playlists = linkedMapOf<String, SpotifyPlaylistEntity>()
        val items = mutableMapOf<String, List<PlaylistItemEntity>>()

        override suspend fun playlists() = playlists.values.toList()

        override suspend fun savePlaylists(playlists: List<SpotifyPlaylistEntity>) {
            playlists.forEach { this.playlists[it.id] = it }
        }

        override suspend fun deletePlaylists(ids: List<String>) {
            ids.forEach {
                playlists.remove(it)
                items.remove(it)
            }
        }

        override suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) {
            this.items[playlist.id] = items
            playlists[playlist.id] = playlist
        }

        val pending = mutableSetOf<String>()

        override suspend fun pendingChanges() = pending
    }

    private val store = MemoryStore()
    private val api = spotify.api()
    private val sync = SpotifySync(api, store)

    @After
    fun stop() = spotify.close()

    private fun requestsDuring(block: () -> Unit): List<String> {
        val before = spotify.apiRequests().size
        block()
        return spotify.apiRequests().drop(before)
    }

    @Test
    fun aPlaylistWithChangesWaitingIsNotReadAgain() = runBlocking {
        spotify.playlists += FakeSpotify.playlist("a", "a1")
        spotify.items["a"] = listOf(FakeSpotify.song("1"))
        sync.sync("me")
        assertEquals("me", store.playlists["a"]?.ownerId)
        // Changed here (a rename waiting) and on Spotify: the stored playlist stays until it's sent.
        store.playlists["a"] = store.playlists.getValue("a").copy(name = "Mine Now")
        store.pending += "a"
        spotify.playlists.single().put("snapshot_id", "a2").put("name", "Theirs")
        spotify.items["a"] = listOf(FakeSpotify.song("2"))
        assertEquals(
            listOf("GET /v1/me/playlists", "GET /v1/me/tracks"),
            requestsDuring {
                runBlocking { sync.sync("me") }
            }
        )
        assertEquals("Mine Now", store.playlists["a"]?.name)
        assertEquals(listOf("spotify:track:1"), store.items["a"]?.map { it.uri })
    }

    @Test
    fun onlyChangedPlaylistsAreReadAgain() = runBlocking {
        spotify.playlists += FakeSpotify.playlist("a", "a1")
        spotify.playlists += FakeSpotify.playlist("b", "b1")
        spotify.items["a"] = listOf(FakeSpotify.song("1"), FakeSpotify.song("2"), FakeSpotify.song("3"))
        spotify.items["b"] = listOf(FakeSpotify.song("4"))
        spotify.liked += FakeSpotify.song("9")

        val first = sync.sync("me")
        assertEquals(2, first.read)
        assertTrue(first.likedRead)
        assertEquals(listOf("spotify:track:1", "spotify:track:2", "spotify:track:3"), store.items["a"]?.map { it.uri })
        assertEquals(listOf(0, 1), store.playlists().filter { it.id != LIKED_SONGS }.map { it.position })
        assertEquals(3, store.playlists["a"]?.total)
        assertTrue(store.playlists["a"]!!.owned)
        assertEquals(-1, store.playlists[LIKED_SONGS]?.position)

        // Nothing changed: the list and Liked Songs' first page only.
        val unchanged = requestsDuring { runBlocking { assertEquals(0, sync.sync("me").read) } }
        assertEquals(listOf("GET /v1/me/playlists", "GET /v1/me/tracks"), unchanged)

        // "b" changed: only "b" is read.
        spotify.playlists[1] = FakeSpotify.playlist("b", "b2")
        spotify.items["b"] = listOf(FakeSpotify.song("4"), FakeSpotify.song("5"))
        val changed = requestsDuring { runBlocking { sync.sync("me") } }
        assertEquals(listOf("GET /v1/me/playlists", "GET /v1/playlists/b/items", "GET /v1/me/tracks"), changed)
        assertEquals(2, store.items["b"]?.size)
        assertEquals("b2", store.playlists["b"]?.readSnapshotId)
    }

    @Test
    fun othersPlaylistsAreAskedOncePerSnapshot() = runBlocking {
        spotify.playlists += FakeSpotify.playlist("theirs", "t1", owner = "someone", total = 30)
        spotify.hidden += "theirs"
        val result = sync.sync("me")
        assertEquals(1, result.hidden)
        val theirs = store.playlists.getValue("theirs")
        assertTrue(theirs.itemsHidden)
        assertFalse(theirs.owned)
        assertEquals(30, theirs.total)
        assertEquals("SOMEONE", theirs.ownerName)

        val again = requestsDuring { runBlocking { sync.sync("me") } }
        assertFalse(again.any { "theirs" in it })

        // A new snapshot is asked once more; now Spotify shares it.
        spotify.playlists[0] = FakeSpotify.playlist("theirs", "t2", owner = "someone")
        spotify.hidden.clear()
        spotify.items["theirs"] = listOf(FakeSpotify.song("x"))
        sync.sync("me")
        assertFalse(store.playlists.getValue("theirs").itemsHidden)
        assertEquals(1, store.items["theirs"]?.size)
    }

    @Test
    fun aPlaylistGoneFromTheListIsDropped() = runBlocking {
        spotify.playlists += FakeSpotify.playlist("a", "a1")
        spotify.playlists += FakeSpotify.playlist("b", "b1")
        spotify.items["a"] = listOf(FakeSpotify.song("1"))
        spotify.items["b"] = listOf(FakeSpotify.song("2"))
        sync.sync("me")
        spotify.playlists.removeAt(0)
        sync.sync("me")
        assertEquals(setOf("b", LIKED_SONGS), store.playlists.keys)
        assertFalse("a" in store.items)
        assertEquals(0, store.playlists.getValue("b").position)
    }

    @Test
    fun aPlaylistWithChangesWaitingStaysAlsoWhenTheListDoesntNameItYet() = runBlocking {
        // Just made on Spotify (Create on Spotify…), its songs waiting to go there.
        store.savePlaylists(
            listOf(SpotifyPlaylistEntity("new", "New", "ME", true, false, "n0", "n0", 0, null, false, 0, "me"))
        )
        store.pending += "new"
        sync.sync("me")
        assertTrue("new" in store.playlists)
    }

    @Test
    fun aPlaylistChangedHereDuringTheSyncKeepsItsChanges() = runBlocking {
        spotify.playlists += FakeSpotify.playlist("a", "a1")
        spotify.items["a"] = listOf(FakeSpotify.song("1"))
        // An edit lands while the sync reads the songs: the store says so from then on.
        var asked = 0
        val edited = object : SpotifyStore by store {
            override suspend fun pendingChanges() = if (asked++ == 0) emptySet() else setOf("a")
        }
        SpotifySync(api, edited).sync("me")
        assertFalse("a" in store.items)
    }

    @Test
    fun likedSongsAreReadAgainOnlyWhenTheirFirstPageChanged() = runBlocking {
        repeat(5) { spotify.liked += FakeSpotify.song("l$it") }
        sync.sync("me")
        assertEquals(5, store.items[LIKED_SONGS]?.size)

        val unchanged = requestsDuring { runBlocking { assertFalse(sync.sync("me").likedRead) } }
        assertEquals(1, unchanged.count { "/me/tracks" in it })

        // A song liked: new on top.
        spotify.liked.add(0, FakeSpotify.song("new", addedAt = "2026-11-22T10:00:00Z"))
        assertTrue(sync.sync("me").likedRead)
        assertEquals("spotify:track:new", store.items[LIKED_SONGS]?.first()?.uri)
        assertEquals(6, store.items[LIKED_SONGS]?.size)

        // One removed further down: the total tells.
        spotify.liked.removeAt(4)
        assertTrue(sync.sync("me").likedRead)
        assertEquals(5, store.items[LIKED_SONGS]?.size)
    }

    @Test
    fun aRateLimitEndsTheSyncAndKeepsWhatWasRead() = runBlocking {
        spotify.playlists += FakeSpotify.playlist("a", "a1")
        spotify.playlists += FakeSpotify.playlist("b", "b1")
        spotify.items["a"] = listOf(FakeSpotify.song("1"))
        spotify.items["b"] = listOf(FakeSpotify.song("2"))
        sync.sync("me")

        spotify.playlists[0] = FakeSpotify.playlist("a", "a2")
        spotify.playlists[1] = FakeSpotify.playlist("b", "b2")
        spotify.items["a"] = listOf(FakeSpotify.song("1"), FakeSpotify.song("3"))
        spotify.items["b"] = listOf(FakeSpotify.song("2"), FakeSpotify.song("4"))
        spotify.interruptsFor["/v1/playlists/b/items"] = 429 to 3600L
        assertThrows(SpotifyException.RateLimited::class.java) { runBlocking { sync.sync("me") } }
        // "a" was read before the wait; "b" waits for the next sync, which reads it.
        assertEquals("a2", store.playlists.getValue("a").readSnapshotId)
        assertEquals(2, store.items["a"]?.size)
        assertEquals("b1", store.playlists.getValue("b").readSnapshotId)
        assertEquals(1, store.items["b"]?.size)
    }

    /**
     * Spotify blocks a kind of request: a long wait on the playlists (the list or one playlist's
     * songs) still reads Liked Songs, another kind, then passes the wait on (Jewelcase's d358022).
     */
    @Test
    fun aWaitOnThePlaylistsStillReadsLikedSongs() = runBlocking {
        repeat(3) { spotify.liked += FakeSpotify.song("l$it") }
        spotify.interruptsFor["/v1/me/playlists"] = 429 to 3600L
        assertThrows(SpotifyException.RateLimited::class.java) { runBlocking { sync.sync("me") } }
        assertEquals(3, store.items[LIKED_SONGS]?.size)

        spotify.interruptsFor.clear()
        spotify.playlists += FakeSpotify.playlist("a", "a1")
        spotify.items["a"] = listOf(FakeSpotify.song("1"))
        spotify.liked.add(0, FakeSpotify.song("new", addedAt = "2026-11-22T10:00:00Z"))
        // A fresh client: the kept wait on "me/playlists" is the other one's.
        val other = SpotifySync(
            spotify.api(),
            store
        )
        spotify.interruptsFor["/v1/playlists/a/items"] = 429 to 3600L
        assertThrows(SpotifyException.RateLimited::class.java) { runBlocking { other.sync("me") } }
        assertEquals("spotify:track:new", store.items[LIKED_SONGS]?.first()?.uri)
    }

    @Test
    fun likedSongsWithChangesWaitingStay() = runBlocking {
        repeat(3) { spotify.liked += FakeSpotify.song("l$it") }
        sync.sync("me")
        spotify.liked.removeAt(0)
        store.pending += LIKED_SONGS
        val asked = requestsDuring { runBlocking { assertFalse(sync.sync("me").likedRead) } }
        assertEquals(0, asked.count { "/me/tracks" in it })
        assertEquals(3, store.items[LIKED_SONGS]?.size)

        store.pending.clear()
        assertTrue(sync.sync("me").likedRead)
        assertEquals(2, store.items[LIKED_SONGS]?.size)
    }

    /** A change made and sent while the sync reads: nothing waits any more, but what was read is older. */
    @Test
    fun aChangeSentWhileItsPlaylistIsReadWins() = runBlocking {
        spotify.playlists += FakeSpotify.playlist("a", "a1")
        spotify.items["a"] = listOf(FakeSpotify.song("1"))
        repeat(3) { spotify.liked += FakeSpotify.song("l$it") }
        sync.sync("me")
        spotify.playlists[0] = FakeSpotify.playlist("a", "a2")
        spotify.liked.removeAt(0)
        var asked = 0
        val sent = object : SpotifyStore by store {
            // The first is the sync's own look at the start; then the read-backs have been stored.
            override suspend fun playlists() = store.playlists().map {
                if (asked == 0) it else it.copy(readSnapshotId = "sent")
            }.also { asked++ }
        }
        store.items["a"] = emptyList()
        assertFalse(SpotifySync(api, sent).sync("me").likedRead)
        assertEquals(0, store.items["a"]?.size)
        assertEquals(3, store.items[LIKED_SONGS]?.size)
    }
}
