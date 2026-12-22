package io.github.sobakah.jewelcase.mobile.spotify

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Web API client against [FakeSpotify]: paging, the 2026 shapes, tokens, rate limits. */
class SpotifyApiTest {
    private val spotify = FakeSpotify()
    private var now = 1_000_000L
    private val slept = mutableListOf<Long>()
    private val blocks = mutableListOf<Pair<String, Long>>()

    private val tokens = MemoryTokens(StoredTokens("AT", "RT", expiresAt = now + 3_600_000))
    private val api = spotify.api(
        tokens,
        clock = { now },
        sleep = { slept += it },
        onBlock = { kind, until -> blocks += kind to until }
    )

    @After
    fun stop() = spotify.close()

    @Test
    fun changesGoOutWithTheirBodiesAndChangeThePlaylist() {
        spotify.playlists += FakeSpotify.playlist("p", "s0")
        spotify.items["p"] = listOf(FakeSpotify.song("a"), FakeSpotify.song("b"), FakeSpotify.song("a"))
        // 150 songs: two adds, the second 100 places further on.
        val many = (0 until 150).map { "spotify:track:n$it" }
        api.addItems("p", many, position = 1)
        assertEquals(listOf(1, 101), spotify.changes.map { it.second.getInt("position") })
        assertEquals(100, spotify.changes[0].second.getJSONArray("uris").length())
        // Every copy of a URI goes; the snapshot given goes along.
        val snapshot = api.removeItems("p", (0 until 150).map { "spotify:track:n$it" } + "spotify:track:a", "s7")
        assertEquals(listOf("spotify:track:b"), spotify.uris("p"))
        assertEquals("DELETE /v1/playlists/p/items", spotify.changes[2].first)
        assertEquals("s7", spotify.changes[2].second.getString("snapshot_id"))
        assertEquals(snapshot, api.playlistSnapshot("p"))
        api.addItems("p", listOf("spotify:track:c", "spotify:track:d"), position = null)
        api.moveItems("p", start = 2, before = 0, length = 1, snapshot = null)
        assertEquals(listOf("spotify:track:d", "spotify:track:b", "spotify:track:c"), spotify.uris("p"))
        api.renamePlaylist("p", "New")
        assertEquals("New", spotify.playlists.single().getString("name"))
    }

    @Test
    fun removingAPlaylistFromTheLibrary() {
        spotify.playlists += FakeSpotify.playlist("p", "s0")
        api.removeFromLibrary("p")
        assertEquals(0, spotify.playlists.size)
        assertEquals("DELETE /v1/me/library", spotify.requests.last())
    }

    @Test
    fun aLongWaitOnChangesDoesNotStopReading() {
        spotify.playlists += FakeSpotify.playlist("p", "s0")
        spotify.items["p"] = emptyList()
        spotify.interrupts += 429 to 600L
        assertThrows(SpotifyException.RateLimited::class.java) { api.addItems("p", listOf("spotify:track:a"), null) }
        assertEquals("playlists changes", blocks.single().first)
        assertThrows(SpotifyException.RateLimited::class.java) { api.renamePlaylist("p", "x") }
        assertEquals(0, api.playlistItems("p").size)
    }

    @Test
    fun allPagesOfThePlaylistsAreRead() {
        repeat(5) { spotify.playlists += FakeSpotify.playlist("p$it", "s$it") }
        spotify.playlists += JSONObject().put("name", "no id") // skipped
        val playlists = api.playlists()
        assertEquals(listOf("p0", "p1", "p2", "p3", "p4"), playlists.map { it.id })
        assertEquals(3, spotify.apiRequests().size)
        assertEquals("https://i.scdn.co/p0", playlists[0].imageUrl)
        assertEquals("ME", playlists[0].ownerName)
        // A pause between pages, gently.
        assertTrue(slept.all { it == SpotifyApi.PAGE_PAUSE_MS })
    }

    @Test
    fun itemsInBothShapesWithTheImageNearest300() {
        spotify.items["p"] = listOf(
            FakeSpotify.song("a", isrc = "kra302300001"),
            FakeSpotify.song("b", oldShape = true),
            // An episode keeps its position but is no song.
            JSONObject().put("item", JSONObject().put("type", "episode").put("uri", "spotify:episode:x")),
            // Relinked for the country: the playlist holds the original.
            FakeSpotify.song("c").apply {
                getJSONObject("item").put("linked_from", JSONObject().put("uri", "spotify:track:original"))
            }
        )
        val entries = api.playlistItems("p")
        assertEquals(listOf(0, 1, 2, 3), entries.map { it.position })
        assertEquals("spotify:track:a", entries[0].song?.uri)
        assertEquals("KRA302300001", entries[0].song?.isrc)
        assertEquals("https://i.scdn.co/300", entries[0].song?.imageUrl)
        assertEquals(1767323045L, entries[0].addedAt)
        assertEquals("Song b", entries[1].song?.title)
        assertNull(entries[2].song)
        assertEquals("spotify:track:original", entries[3].song?.uri)
    }

    @Test
    fun othersPlaylistsAnswer403() {
        spotify.hidden += "theirs"
        val e = assertThrows(SpotifyException.Status::class.java) { api.playlistItems("theirs") }
        assertEquals(403, e.status)
    }

    @Test
    fun anExpiredTokenIsRefreshedOnceAndKept() {
        spotify.validToken = "AT-new-on-server" // the stored "AT" no longer works
        spotify.liked += FakeSpotify.song("x")
        // The server's refresh hands out AT2 and from then on takes it.
        assertEquals(1, api.likedFirstPage().total)
        assertEquals("AT2", tokens.tokens?.accessToken)
        assertEquals("RT", tokens.tokens?.refreshToken) // Spotify sent none: the old one stays
        assertEquals(now + 3_600_000, tokens.tokens?.expiresAt)
    }

    @Test
    fun aRevokedRefreshTokenLogsOut() {
        tokens.tokens = StoredTokens("old", "revoked", expiresAt = 0)
        assertThrows(SpotifyException.LoggedOut::class.java) { api.me() }
        assertNull(tokens.tokens)
        assertTrue(spotify.apiRequests().isEmpty())
    }

    @Test
    fun aShortRateLimitIsWaitedOutOnce() {
        spotify.interrupts += 429 to 3L
        assertEquals("me", api.me().id)
        assertEquals(listOf(3000L), slept)
        assertTrue(blocks.isEmpty())
    }

    @Test
    fun aLongRateLimitBlocksThatKindWithoutAskingAgain() {
        spotify.interrupts += 429 to 7200L
        val e = assertThrows(SpotifyException.RateLimited::class.java) { api.playlists() }
        assertEquals(7200L, e.waitSeconds)
        assertEquals(listOf("me/playlists" to now + 7_200_000), blocks)
        assertEquals(now + 7_200_000, api.blockedUntil())

        val asked = spotify.apiRequests().size
        now += 3_600_000
        val again = assertThrows(SpotifyException.RateLimited::class.java) { api.playlists() }
        assertEquals(3600L, again.waitSeconds)
        assertEquals(asked, spotify.apiRequests().size)
        // Other kinds still go.
        assertEquals("me", api.me().id)

        now += 3_600_001
        assertTrue(api.playlists().isEmpty())
        assertNull(api.blockedUntil())
    }

    @Test
    fun blocksKeptFromBeforeAreRespected() {
        val api = SpotifyApi(
            tokens,
            SpotifyAuth(),
            apiBase = spotify.base,
            clock = { now },
            keptBlocks = { mapOf("me/tracks" to now + 60_000, "me/playlists" to now - 1) }
        )
        assertThrows(SpotifyException.RateLimited::class.java) { api.likedFirstPage() }
        assertTrue(spotify.apiRequests().isEmpty())
        // A block that's over is none.
        assertTrue(api.playlists().isEmpty())
    }

    @Test
    fun requestsAreCountedByKind() {
        spotify.playlists += FakeSpotify.playlist("a", "s")
        spotify.items["a"] = emptyList()
        api.playlists()
        api.playlistItems("a")
        api.me()
        assertEquals("me 1, me/playlists 1, playlists 1", api.takeRequestCounts())
        assertNull(api.takeRequestCounts())
    }

    @Test
    fun requestKinds() {
        assertEquals("me/playlists", SpotifyApi.requestKind("https://api.spotify.com/v1/me/playlists?limit=50"))
        assertEquals("me/tracks", SpotifyApi.requestKind("https://api.spotify.com/v1/me/tracks"))
        assertEquals("playlists", SpotifyApi.requestKind("https://api.spotify.com/v1/playlists/abc/items?offset=50"))
        assertEquals("me", SpotifyApi.requestKind("https://api.spotify.com/v1/me"))
    }

    @Test
    fun theDeviceSpotifyPlaysOnAndNothingPlaying() {
        assertNull(api.player())
        spotify.device = JSONObject().put("name", "Living Room").put("type", "Speaker").put("is_active", true)
        assertEquals(SpotifyDevice("Living Room", "Speaker"), api.player())
        assertEquals("me/player 2", api.takeRequestCounts())
    }

    @Test
    fun searchAsksForTenSongsWithoutTheMarket() {
        spotify.found += FakeSpotify.song("s1", title = "Wildflower", isrc = "kra302300001")
        val songs = api.searchSongs("wildflower rm")
        assertEquals("wildflower rm", spotify.lastSearch["q"])
        assertEquals(listOf("spotify:track:s1"), songs.map { it.uri })
        assertEquals("KRA302300001", songs[0].isrc)
        assertEquals(setOf("type", "limit", "q"), spotify.lastSearch.keys)
    }

    @Test
    fun theSearchTabAsksForSongsAlbumsAndArtistsAtOnce() {
        spotify.found += FakeSpotify.song("s1", title = "Wildflower")
        spotify.foundAlbums += FakeSpotify.album("al1", name = "Indigo", artist = "RM", year = 2022, tracks = 10)
        spotify.foundArtists += FakeSpotify.artist("a1", "RM")
        val found = api.search("rm")
        assertEquals("rm", spotify.lastSearch["q"])
        assertEquals("track,album,artist", spotify.lastSearch["type"])
        assertEquals(listOf("spotify:track:s1"), found.songs.map { it.uri })
        assertEquals(listOf("Indigo"), found.albums.map { it.name })
        assertEquals(listOf("RM"), found.albums[0].artists)
        assertEquals(2022, found.albums[0].year)
        assertEquals(listOf("a1"), found.artists.map { it.id })
        // One request for all three.
        assertEquals(1, spotify.requests.count { it.startsWith("GET /v1/search") })
    }

    @Test
    fun anArtistSearchKeepsTheArtistsOfExactlyThatName() {
        spotify.foundArtists += FakeSpotify.artist("a1", "IVE")
        spotify.foundArtists += FakeSpotify.artist("a2", "IVE (아이브) Tribute")
        spotify.foundArtists += FakeSpotify.artist("a3", "ive")
        assertEquals(listOf("a1", "a3"), api.searchArtists("IVE").map { it.id })
        assertEquals("IVE", spotify.lastSearch["q"])
        assertEquals("https://i.scdn.co/a1", api.searchArtists("IVE")[0].imageUrl)
    }

    @Test
    fun likedSongsPageByPage() {
        repeat(5) { spotify.liked += FakeSpotify.song("l$it") }
        val first = api.likedFirstPage()
        assertEquals(5, first.total)
        assertEquals(2, first.items.size)
        val rest = api.likedRest(first)
        assertEquals(listOf(2, 3, 4), rest.map { it.position })
        assertFalse(rest.any { it.song == null })
    }

    @Test
    fun albumsArtistsAndAnAlbumsSongsPageByPage() {
        repeat(5) { spotify.savedAlbums += FakeSpotify.album("al$it") }
        repeat(5) { spotify.followed += FakeSpotify.artist("ar$it", "Artist $it") }
        spotify.albums["long"] = FakeSpotify.album("long") to
            List(5) { FakeSpotify.albumTrack("t$it", "Song $it", it + 1) }

        val first = api.savedAlbumsFirstPage()
        assertEquals(5, first.total)
        assertEquals(List(5) { "al$it" }, (first.items + api.savedAlbumsRest(first)).map { it.id })
        val (total, artists) = api.followedArtists()
        assertEquals(5, total)
        assertEquals(List(5) { "ar$it" }, artists.map { it.id })
        assertEquals(listOf(1, 2, 3, 4, 5), api.album("long").second.map { it.number })
    }
}
