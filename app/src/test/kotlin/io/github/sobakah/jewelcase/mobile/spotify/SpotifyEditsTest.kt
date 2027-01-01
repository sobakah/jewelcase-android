package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity.Companion.LIKED_SONGS
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySync.Companion.toItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Changes to Spotify playlists (DESIGN.md §5.5) against a stand-in Spotify. */
class SpotifyEditsTest {
    private val spotify = FakeSpotify()
    private val api = spotify.api()
    private val store = MemoryStore()
    private val scope = CoroutineScope(Job())
    private val edits = SpotifyEdits(api, store, scope, log = {})
    private val said = mutableListOf<SpotifyEdits.Message>()

    /** Unconfined: a message is noted before the call that sends it goes on. */
    private val listening = scope.launch(Dispatchers.Unconfined) { edits.messages.collect { said += it } }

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

    /** Until every change went out and nothing is sent, then a moment for a send to follow. */
    private suspend fun settle() {
        withTimeout(5_000) {
            while (store.outbox.isNotEmpty() || edits.sending.value != null) delay(10)
        }
        delay(300)
    }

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
        assertEquals(emptyList<SpotifyEdits.Message>(), said)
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
    fun removingSeveralCopiesIsOneEdit() = runBlocking {
        playlist("a", "b", "a", "c", "a")
        // Two of the three a's and c; the a at 4 stays.
        assertEquals(SpotifyEdits.Edit.Done, edits.removeAll("p", listOf(0, 2, 3)))
        assertEquals(listOf("b", "a"), mine())
        assertEquals(1, store.outbox.size)
        edits.flush()
        assertEquals(listOf("b", "a"), theirs())
        // Nothing at those positions any more.
        assertEquals(SpotifyEdits.Edit.NotFound, edits.removeAll("p", listOf(7)))
        assertTrue(store.outbox.isEmpty())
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

    /** It was gone as soon as Spotify refused it, before the second attempt got an answer. */
    @Test
    fun aRefusedChangeWaitsUntilItsSecondAttemptIsAnswered() = runBlocking {
        playlist("a", "b", "c")
        edits.remove("p", 0)
        edits.add("p", listOf(song("x")))
        spotify.refusingOnce += "POST /v1/playlists/p/items"
        // The second page of the songs isn't given.
        spotify.pageSize = 1
        spotify.hold = { if (it == "GET /v1/playlists/p/items") spotify.interrupts += 503 to null }
        edits.flush()
        // The removal went out; the addition waits, though Spotify couldn't be read.
        assertEquals(listOf("b", "c"), theirs())
        assertEquals(1, store.outbox.size)
        assertEquals(listOf("b", "c", "x"), mine())
        spotify.hold = {}
        edits.flush()
        assertEquals(listOf("b", "c", "x"), theirs())
        assertEquals(listOf("b", "c", "x"), mine())
        assertTrue(store.outbox.isEmpty())
    }

    /** Spotify removes every copy of a song: the others weren't put back. */
    @Test
    fun aRefusedRemovalKeepsTheOtherCopies() = runBlocking {
        playlist("a", "b", "a")
        edits.remove("p", 0)
        spotify.refusingOnce += "DELETE /v1/playlists/p/items"
        edits.flush()
        assertEquals(listOf("b", "a"), theirs())
        assertEquals(listOf("b", "a"), mine())
    }

    /** The second removal took both copies: the first, tried again, put one back. */
    @Test
    fun aRefusedRemovalDoesntUndoALaterOne() = runBlocking {
        playlist("a", "b", "a")
        edits.remove("p", 0)
        edits.remove("p", 1)
        spotify.refusingOnce += "DELETE /v1/playlists/p/items"
        edits.flush()
        assertEquals(listOf("b"), theirs())
        assertEquals(listOf("b"), mine())
    }

    /** Refused, and then not read back: the song Spotify never took stayed here for good. */
    @Test
    fun afterARefusalThatCouldntBeReadBackTheSongsCountAsUnread() = runBlocking {
        playlist("a", "b")
        liked("a")
        spotify.refusing += "p"
        spotify.refusingLibrary += "spotify:track:x"
        edits.add("p", listOf(song("x")))
        edits.add(LIKED_SONGS, listOf(song("x")))
        spotify.interruptsFor["/v1/me/tracks"] = 503 to null
        // The second attempt reads both pages; the read-back after it gets only the first.
        spotify.pageSize = 1
        var pages = 0
        spotify.hold = {
            if (it == "GET /v1/playlists/p/items" && ++pages == 3) spotify.interrupts += 503 to null
        }
        edits.flush()
        assertEquals(listOf(null, null), listOf("p", LIKED_SONGS).map { store.playlist(it)?.readSnapshotId })
    }

    /** Asked for after the songs, a newer snapshot hid what had changed in between. */
    @Test
    fun aChangeMadeElsewhereDuringTheReadBackIsReadNextTime() = runBlocking {
        playlist("a")
        edits.rename("p", "Mine too")
        spotify.hold = {
            if (it == "GET /v1/playlists/p/items") {
                spotify.hold = {}
                spotify.changeElsewhere("p", listOf("spotify:track:a", "spotify:track:y"))
            }
        }
        edits.flush()
        assertEquals(listOf("a"), mine())
        assertNotEquals(api.playlistSnapshot("p"), store.playlist("p")?.readSnapshotId)
    }

    @Test
    fun aWaitOrNoConnectionKeepsTheChanges() = runBlocking {
        playlist("a")
        edits.add("p", listOf(song("x")))
        spotify.interrupts += 429 to 600L
        edits.flush()
        assertEquals(1, store.outbox.size)
        assertEquals(listOf("a"), theirs())
        spotify.close()
        edits.flush()
        assertEquals(1, store.outbox.size)
        assertEquals(listOf("a", "x"), mine())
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

    @Test
    fun anEditDuringASendDoesntCutItOffSoNothingGoesTwice() = runBlocking {
        playlist("a")
        edits.add("p", listOf(song("x")))
        var once = true
        store.onDelete = {
            // Spotify took the addition; now an edit elsewhere (or the app coming back) schedules.
            if (once) {
                once = false
                edits.schedule(50)
                delay(20)
            }
        }
        edits.schedule(0)
        settle()
        assertEquals(listOf("a", "x"), theirs())
        assertTrue(store.outbox.isEmpty())
    }

    @Test
    fun aListingNewerThanTheSongsStoredMakesTheChangesPlacedAgain() = runBlocking {
        playlist("a", "b", "c")
        // The desktop put z first; the sync listed the new snapshot but didn't read the songs yet.
        spotify.changeElsewhere("p", listOf("spotify:track:z", "spotify:track:a", "spotify:track:b", "spotify:track:c"))
        store.playlists["p"] = store.playlists.getValue("p")
            .copy(snapshotId = spotify.playlists.single().getString("snapshot_id"))
        edits.move("p", 2, 0)
        edits.flush()
        // c to the start, not b (Spotify's position 2 now).
        assertEquals(listOf("c", "z", "a", "b"), theirs())
    }

    @Test
    fun aLargeAdditionWaitsAsAdditionsOfAHundredSongs() = runBlocking {
        playlist("a")
        edits.add("p", (1..150).map { song("n$it") })
        val adds = store.outbox.map { SpotifyEdits.Op.of(it.op) as SpotifyEdits.Op.Add }
        assertEquals(listOf(100, 50), adds.map { it.uris.size })
        assertEquals(listOf(1 to "spotify:track:a", 101 to "spotify:track:n100"), adds.map { it.position to it.after })
        edits.flush()
        assertEquals(listOf("a") + (1..150).map { "n$it" }, theirs())
    }

    @Test
    fun anEditWhoseCallerIsGoneIsStillQueuedWhole() = runBlocking {
        playlist("a", "b", "c")
        store.onQueue = { delay(50) }
        val caller = scope.launch { edits.follow("p", listOf(song("c"), song("b"), song("x"))) }
        delay(20)
        caller.cancel()
        caller.join()
        withTimeout(2_000) { while (store.outbox.size < 3) delay(10) }
        store.onQueue = {}
        edits.flush()
        assertEquals(listOf("c", "b", "x"), theirs())
    }

    @Test
    fun aPlaylistThatCantBeReadDoesntHoldBackTheOthers() = runBlocking {
        playlist("a")
        spotify.playlists += FakeSpotify.playlist("q", "q0")
        spotify.items["q"] = listOf(FakeSpotify.song("b"))
        store.replaceItems(
            SpotifyPlaylistEntity("q", "Other", "ME", true, false, "q0", "q0", 1, null, false, 1, "me"),
            api.playlistItems("q").toItems("q")
        )
        edits.add("p", listOf(song("x")))
        edits.add("q", listOf(song("y")))
        // p's snapshot can't be read now (403): q's changes go anyway.
        spotify.interruptsFor["/v1/playlists/p"] = 403 to null
        edits.flush()
        assertEquals(listOf("b", "y"), spotify.uris("q").map { it.substringAfterLast(':') })
        assertEquals(1, store.outbox.size)
    }

    @Test
    fun aCoverDuringASendWaitsForItInsteadOfBeingDropped() = runBlocking {
        playlist("a")
        edits.add("p", listOf(song("x")))
        var result: SpotifyEdits.Edit? = null
        var once = true
        store.onDelete = {
            if (once) {
                once = false
                result = edits.cover("p", byteArrayOf(1, 2, 3))
            }
        }
        edits.flush()
        assertEquals(SpotifyEdits.Edit.Done, result)
        edits.flush()
        assertEquals("AQID", spotify.covers["p"])
        assertEquals(listOf("a", "x"), theirs())
    }

    @Test
    fun aSongAddedHereGetsWhatSpotifyKnowsOfIt() = runBlocking {
        playlist("a")
        spotify.tracks["x"] = FakeSpotify.song("x").getJSONObject("item")
            .put("external_ids", JSONObject().put("isrc", "KRA382000001"))
        edits.add("p", listOf(song("x")))
        edits.flush()
        assertEquals(listOf("a", "x"), mine())
        assertEquals("KRA382000001", store.items("p").last().isrc)
    }

    /** Spotify's Liked Songs with [songs], read into the store as the sync would. */
    private fun liked(vararg songs: String) = runBlocking {
        spotify.liked += songs.map { FakeSpotify.song(it) }
        val first = api.likedFirstPage()
        val snapshot = SpotifySync.likedSnapshot(first)
        val entity =
            SpotifyPlaylistEntity(LIKED_SONGS, "", null, true, false, snapshot, snapshot, songs.size, null, false, -1)
        store.replaceItems(entity, (first.items + api.likedRest(first)).toItems(LIKED_SONGS))
    }

    private fun likedHere() = runBlocking { store.items(LIKED_SONGS).map { it.uri.substringAfterLast(':') } }
    private fun likedThere() = spotify.liked.map { it.getJSONObject("item").getString("uri").substringAfterLast(':') }

    @Test
    fun aLikedSongComesFirstAndOnlyOnce() = runBlocking {
        liked("a", "b", "c")
        edits.add(LIKED_SONGS, listOf(song("b"), song("x"), song("x")))
        assertEquals(listOf("x", "a", "b", "c"), likedHere())
        assertEquals(listOf("a", "b", "c"), likedThere())

        spotify.requests.clear()
        edits.flush()
        assertEquals(listOf("x", "a", "b", "c"), likedThere())
        assertEquals(listOf("x", "a", "b", "c"), likedHere())
        assertTrue(store.outbox.isEmpty())
        // The first page (two songs here) says it's as sent: the rest isn't read again.
        assertEquals(listOf("PUT /v1/me/library", "GET /v1/me/tracks"), spotify.apiRequests())
        val kept = store.playlist(LIKED_SONGS)
        assertEquals(SpotifySync.likedSnapshot(api.likedFirstPage()), kept?.readSnapshotId)
        assertEquals(4, kept?.total)

        // Already there: nothing to send.
        edits.add(LIKED_SONGS, listOf(song("c")))
        assertTrue(store.outbox.isEmpty())
    }

    @Test
    fun songsLeaveLikedSongsAndASongLikedElsewhereIsTaken() = runBlocking {
        liked("a", "b", "c", "d")
        assertEquals(SpotifyEdits.Edit.Done, edits.removeAll(LIKED_SONGS, listOf(1, 3)))
        assertEquals(listOf("a", "c"), likedHere())
        spotify.liked.add(0, FakeSpotify.song("new"))
        edits.flush()
        assertEquals(listOf("new", "a", "c"), likedThere())
        assertEquals(listOf("new", "a", "c"), likedHere())
        assertEquals(emptyList<SpotifyEdits.Message>(), said)
    }

    @Test
    fun manySongsAreLikedFortyAtATime() = runBlocking {
        liked("a")
        val songs = (1..90).map { song("s$it") }
        edits.add(LIKED_SONGS, songs.take(30))
        edits.add(LIKED_SONGS, songs.drop(30))
        edits.flush()
        assertEquals(91, spotify.liked.size)
        // The songs added last on top, each time in the order they were chosen.
        assertEquals((31..90).map { "s$it" } + (1..30).map { "s$it" } + "a", likedThere())
        assertEquals(likedThere(), likedHere())
    }

    @Test
    fun aLikeSpotifyRefusesGoesAgain() = runBlocking {
        liked("a", "b", "c")
        spotify.refusingLibrary += "spotify:track:x"
        edits.add(LIKED_SONGS, listOf(song("x")))
        edits.flush()
        assertEquals(listOf("a", "b", "c"), likedHere())
        assertTrue(store.outbox.isEmpty())
        assertEquals(listOf(SpotifyEdits.Message.Refused("")), said.toList())
    }

    @Test
    fun aLikeWhoseAnswerGotLostIsSentAgain() = runBlocking {
        liked("a")
        edits.add(LIKED_SONGS, listOf(song("x")))
        spotify.interruptsFor["/v1/me/library"] = 503 to null
        edits.flush()
        assertEquals(listOf("x", "a"), likedHere())
        assertEquals(1, store.outbox.size)
        spotify.interruptsFor.clear()
        edits.flush()
        assertEquals(listOf("x", "a"), likedThere())
        assertTrue(store.outbox.isEmpty())
    }

    @Test
    fun songsLikedOneAfterAnotherCostNoFullRead() = runBlocking {
        liked("a", "b", "c", "d")
        edits.add(LIKED_SONGS, listOf(song("x")))
        edits.add(LIKED_SONGS, listOf(song("y")))
        spotify.requests.clear()
        edits.flush()
        assertEquals(listOf("y", "x", "a", "b", "c", "d"), likedThere())
        assertEquals(likedThere(), likedHere())
        assertEquals(listOf("PUT /v1/me/library", "GET /v1/me/tracks"), spotify.apiRequests())

        // Spotify orders songs liked together its own way: taken from the first page alone.
        edits.add(LIKED_SONGS, listOf(song("v"), song("w")))
        spotify.hold = { if (it == "PUT /v1/me/library") spotify.likesReversed = true }
        spotify.requests.clear()
        edits.flush()
        assertEquals(listOf("w", "v", "y", "x", "a", "b", "c", "d"), likedHere())
        assertEquals(listOf("PUT /v1/me/library", "GET /v1/me/tracks"), spotify.apiRequests())
    }

    @Test
    fun aWaitForLikesLetsPlaylistsGoOn() = runBlocking {
        playlist("a")
        liked("l")
        spotify.interruptsFor["/v1/me/library"] = 429 to 3600L
        edits.add(LIKED_SONGS, listOf(song("x")))
        edits.add("p", listOf(song("y")))
        edits.flush()
        assertEquals(listOf("a", "y"), theirs())
        assertEquals(listOf(LIKED_SONGS), store.pending())
    }
}
