package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyVersionEntity
import io.github.sobakah.jewelcase.mobile.matching.MatchStore
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A library song's Spotify version (DESIGN.md §5.5), with the real matching. */
class SpotifyVersionsTest {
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

    private val library = mutableListOf(
        MatchSongRow(7, "Yun", "RM", "RM", "Indigo", 200_000, emptyList(), "FLAC"),
        MatchSongRow(8, "Wild Flower", "RM", "RM", "Indigo", 270_000, listOf("KRA302200001"), "FLAC")
    )
    private val matcher = Matcher(
        object : MatchStore {
            override suspend fun matchSongs() = library
            override suspend fun remoteSongs() = emptyList<RemoteSongRow>()
            override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) = Unit
        }
    )
    private val cache = mutableMapOf<Long, SpotifyVersionEntity>()
    private var known: Pair<Long, PlaylistItemEntity>? = null
    private val store = object : VersionStore {
        override suspend fun version(trackId: Long) = cache[trackId]
        override suspend fun saveVersion(version: SpotifyVersionEntity) {
            cache[version.trackId] = version
        }
        override suspend fun knownUri(trackId: Long) = known?.takeIf { it.first == trackId }?.second?.uri
        override suspend fun itemWithUri(uri: String) = known?.second?.takeIf { it.uri == uri }
        override suspend fun song(trackId: Long) = library.firstOrNull { it.id == trackId }
    }
    private var now = 1_000_000L
    private val versions = SpotifyVersions(api, matcher, store, clock = { now }, sleep = {})

    @After
    fun stop() = spotify.close()

    private fun searches() = spotify.apiRequests().count { it.startsWith("GET /v1/search") }

    @Test
    fun anIsrcFindsItSurelyAndItIsKept() = runBlocking {
        spotify.found += FakeSpotify.song("w", "Wild Flower (with youjeen)", "RM", 270_000, isrc = "KRA302200001")
        val version = versions.find(8)!!
        assertEquals("spotify:track:w" to true, version.item.uri to version.sure)
        assertEquals("isrc:KRA302200001", spotify.lastQuery)
        assertEquals(1, searches())
        // Kept: no second search.
        versions.find(8)
        assertEquals(1, searches())
    }

    @Test
    fun aLikelyOneIsGivenAsUnsureAfterEveryWayWasTried() = runBlocking {
        // 6 s longer: likely, not sure.
        spotify.found += FakeSpotify.song("y", "Yun", "RM", 206_000)
        val version = versions.find(7)!!
        assertEquals("spotify:track:y" to false, version.item.uri to version.sure)
        // Title and artist twice over, then the title alone (no ISRC; album artist = artist).
        assertEquals(3, searches())
    }

    @Test
    fun notFoundIsKeptForThirtyDays() = runBlocking {
        spotify.found += FakeSpotify.song("o", "Other Song", "Someone", 100_000)
        assertNull(versions.find(7))
        val asked = searches()
        assertNull(versions.find(7))
        assertEquals(asked, searches())
        now += SpotifyVersions.RETRY_NOT_FOUND_MS
        versions.find(7)
        assertEquals(asked * 2, searches())
    }

    @Test
    fun aKnownMatchNeedsNoRequest() = runBlocking {
        known = 7L to PlaylistItemEntity(
            "p", 3, "spotify:track:k", "Yun", listOf("RM"), "Indigo", 200_000, null, null, null, false, true
        )
        assertEquals("spotify:track:k", versions.find(7)?.item?.uri)
        assertEquals(0, searches())
    }

    @Test
    fun aSpotifyLocalFileIsNoVersionToAdd() = runBlocking {
        // The file matches a "local file" of a Spotify playlist: Spotify takes no such URI.
        known = 7L to PlaylistItemEntity(
            "p", 3, "spotify:local:RM:Indigo:Yun:200", "Yun", listOf("RM"), "Indigo", 200_000, null, null, null,
            true, false
        )
        spotify.found += FakeSpotify.song("y", "Yun", "RM", 200_000)
        assertEquals("spotify:track:y", versions.find(7)?.item?.uri)
    }
}
