package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.matching.MatchStore
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Search tab's Spotify part: songs, albums and artists in one request, with the library's copies. */
class SpotifySearchTest {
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

    private val matcher = Matcher(
        object : MatchStore {
            override suspend fun matchSongs() =
                listOf(MatchSongRow(8, "Wild Flower", "RM", "RM", "Indigo", 270_000, listOf("KRA302200001"), "FLAC"))
            override suspend fun remoteSongs() = emptyList<RemoteSongRow>()
            override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) = Unit
        }
    )

    @After
    fun stop() = spotify.close()

    private fun searches() = spotify.apiRequests().count { it.startsWith("GET /v1/search") }

    @Test
    fun songsAlbumsAndArtistsComeWithTheLibrarysCopies() = runBlocking {
        spotify.found += FakeSpotify.song("w", "Wild Flower (with youjeen)", "RM", 270_000, isrc = "KRA302200001")
        spotify.found += FakeSpotify.song("x", "Something Else", "Someone", 180_000)
        spotify.foundAlbums += FakeSpotify.album("indigo", name = "Indigo", artist = "RM")
        spotify.foundAlbums += FakeSpotify.album("other", name = "Other", artist = "Someone")
        spotify.foundArtists += FakeSpotify.artist("rm", "RM")
        spotify.foundArtists += FakeSpotify.artist("someone", "Someone")
        val search = SpotifySearch(
            api,
            matcher,
            libraryAlbums = { albums -> albums.map { if (it.name == "Indigo") "album-key" else null } },
            libraryArtist = { name -> if (name == "RM") "artist-key" else null },
            log = {}
        )

        val found = search.search("rm ")
        assertEquals(listOf(8L, null), found.songs.map { it.libraryTrackId })
        assertEquals(listOf("album-key", null), found.albums.map { it.libraryAlbumKey })
        assertEquals(listOf("indigo", "other"), found.albums.map { it.album.id })
        assertEquals(listOf("artist-key", null), found.artists.map { it.libraryArtistKey })
        assertEquals(1, searches())

        // Each query once while the app runs (case and spaces aside).
        search.search("RM")
        assertEquals(1, searches())
    }

    @Test
    fun theLibrarysCopiesAreFoundAgainWithoutAskingSpotifyAgain() = runBlocking {
        spotify.foundAlbums += FakeSpotify.album("indigo", name = "Indigo", artist = "RM")
        var albumKey: String? = "album-key"
        val search = SpotifySearch(
            api,
            matcher,
            libraryAlbums = { albums -> albums.map { albumKey } },
            log = {}
        )
        assertEquals(listOf("album-key"), search.search("indigo").albums.map { it.libraryAlbumKey })
        // The album left the library (a rescan, another folder): the same query no longer opens it.
        albumKey = null
        assertEquals(listOf(null), search.search("indigo").albums.map { it.libraryAlbumKey })
        assertEquals(1, searches())
    }
}
