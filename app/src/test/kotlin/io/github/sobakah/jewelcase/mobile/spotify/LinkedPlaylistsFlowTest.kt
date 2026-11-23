package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyVersionEntity
import io.github.sobakah.jewelcase.mobile.matching.MatchStore
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySync.Companion.toItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A local playlist linked with a Spotify playlist, against a stand-in Spotify (DESIGN.md §5.5). */
class LinkedPlaylistsFlowTest {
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
    private val store = MemoryStore()
    private val scope = CoroutineScope(Job())
    private val edits = SpotifyEdits(api, store, scope, log = {})
    private val versions = SpotifyVersions(
        api,
        Matcher(
            object : MatchStore {
                override suspend fun matchSongs() = emptyList<MatchSongRow>()
                override suspend fun remoteSongs() = emptyList<RemoteSongRow>()
                override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) = Unit
            }
        ),
        object : VersionStore {
            override suspend fun version(trackId: Long): SpotifyVersionEntity? = null
            override suspend fun saveVersion(version: SpotifyVersionEntity) = Unit
            override suspend fun knownUri(trackId: Long): String? = null
            override suspend fun itemWithUri(uri: String): PlaylistItemEntity? = null
            override suspend fun song(trackId: Long): MatchSongRow? = null
        },
        sleep = {}
    )
    private val linked =
        LinkedPlaylists(store, api, edits, versions, user = { "me" to "ME" }, clock = { 1_000 }, log = {})

    init {
        edits.afterSend = linked::refresh
    }

    @After
    fun stop() {
        scope.cancel()
        spotify.close()
    }

    private fun song(uri: String?, title: String = uri ?: "file") = LocalPlaylistItemEntity(
        playlistId = 1, position = 0, trackId = null, spotifyUri = uri?.let { "spotify:track:$it" }, title = title,
        artists = listOf("A"), album = null, durationMs = 1, imageUrl = null, added = 1
    )

    private fun local(spotifyId: String? = null, snapshot: String? = null) =
        LocalPlaylistEntity(1, "Mine", 1, 1, "sync-1", spotifyId = spotifyId, spotifySnapshot = snapshot)

    /** Spotify's "p" with [songs], read as the sync would. */
    private fun spotifyPlaylist(vararg songs: String) = runBlocking {
        spotify.playlists += FakeSpotify.playlist("p", "s0")
        spotify.items["p"] = songs.map { FakeSpotify.song(it) }
        store.replaceItems(
            SpotifyPlaylistEntity("p", "Mine", "ME", true, false, "s0", "s0", songs.size, null, false, 0, "me"),
            api.playlistItems("p").toItems("p")
        )
    }

    private fun here() = store.localSongs.getValue(1).map { it.spotifyUri?.substringAfterLast(':') ?: it.title }
    private fun theirs(id: String = "p") = spotify.uris(id).map { it.substringAfterLast(':') }

    @Test
    fun anEditWhileTheLastOneGoesOutIsntUndoneBySpotifysVersion() = runBlocking {
        spotifyPlaylist("a", "b")
        store.addLocal(local("p", "s0"), listOf(song("a"), song("b")))
        // First edit: b to the front.
        store.replaceSongs(1, store.localItems(1).reversed())
        linked.localChanged(1)
        // While it goes out, a second edit: a removed.
        var second: Job? = null
        var once = true
        store.onDelete = {
            if (once) {
                once = false
                store.replaceSongs(1, store.localItems(1).filter { it.spotifyUri != "spotify:track:a" })
                second = scope.launch { linked.localChanged(1) }
                delay(50)
            }
        }
        edits.flush()
        second!!.join()
        edits.flush()
        assertEquals(listOf("b"), here())
        assertEquals(listOf("b"), theirs())
    }

    @Test
    fun aNewSpotifyPlaylistIsLinkedAtOnceAndGetsItsSongsThroughTheOutbox() = runBlocking {
        store.addLocal(local(), listOf(song("a"), song(null, "only here"), song("b")))
        val plan = linked.plan(1)
        // Adding the songs fails at first (no connection).
        spotify.interruptsFor["/v1/playlists/made1/items"] = 500 to null
        val id = linked.publish(1, plan, emptySet())
        assertEquals("made1", id)
        assertEquals("made1", store.local.getValue(1).spotifyId)
        assertEquals(emptyList<String>(), theirs(id))
        spotify.interruptsFor.clear()
        edits.flush()
        assertEquals(listOf("a", "b"), theirs(id))
        // Spotify's version read back changes nothing here.
        assertEquals(listOf("a", "only here", "b"), here())
        assertEquals(1, spotify.changes.count { it.first == "POST /v1/me/playlists" })
    }

    @Test
    fun aLinkFromTheDesktopWaitsForSpotifysSongsReadAgain() = runBlocking {
        // The phone's copy of Spotify's playlist is older than the desktop's version, which added x.
        spotifyPlaylist("a")
        store.addLocal(local("p", null), listOf(song("a"), song("x")))
        linked.refresh()
        assertEquals(listOf("a", "x"), here())
        assertNull(store.playlists.getValue("p").readSnapshotId)
        // The next sync reads it.
        spotify.changeElsewhere("p", listOf("spotify:track:a", "spotify:track:x"))
        store.replaceItems(
            store.playlists.getValue("p").copy(readSnapshotId = "s9"),
            api.playlistItems("p").toItems("p")
        )
        linked.refresh()
        assertEquals(listOf("a", "x"), here())
        assertEquals("s9", store.local.getValue(1).spotifySnapshot)
    }
}
