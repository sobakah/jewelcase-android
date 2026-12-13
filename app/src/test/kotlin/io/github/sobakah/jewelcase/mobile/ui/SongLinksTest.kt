package io.github.sobakah.jewelcase.mobile.ui

import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.spotify.FakeShelfDao
import io.github.sobakah.jewelcase.mobile.spotify.FakeSpotify
import io.github.sobakah.jewelcase.mobile.spotify.ShelfMemory
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyApi
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyShelves
import io.github.sobakah.jewelcase.mobile.spotify.StoredTokens
import io.github.sobakah.jewelcase.mobile.spotify.TokenStore
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** *Go to Album* and *Go to Artist*: the library's page first, else Spotify's (Jewelcase's player links). */
class SongLinksTest {
    private val spotify = FakeSpotify()
    private val tokens = object : TokenStore {
        override fun load() = StoredTokens("AT", "RT", expiresAt = Long.MAX_VALUE)

        override fun save(tokens: StoredTokens) = Unit

        override fun clear() = Unit
    }
    private val api = SpotifyApi(tokens, SpotifyAuth(), apiBase = spotify.base, sleep = {})
    private val shelfDao = FakeShelfDao()
    private val shelves = SpotifyShelves(
        api,
        shelfDao,
        object : ShelfMemory {
            override suspend fun savedAlbumsSignature() = null

            override suspend fun setSavedAlbumsSignature(signature: String?) = Unit
        }
    )

    /** The library: song 7 is on album "k1" by "artist-k1"; one artist named "IU". */
    private val library = object : LibraryLinks {
        override suspend fun albumKeyOf(trackId: Long) = if (trackId == 7L) "k1" else null

        override suspend fun creditedArtistKey(albumKey: String) = "artist-$albumKey"

        override suspend fun artistKeyNamed(name: String) = if (name.equals("IU", ignoreCase = true)) "iu" else null
    }
    private val links = SongLinks(library, shelves, api)

    @After
    fun stop() = spotify.close()

    private fun track(id: String, album: JSONObject, vararg artists: Pair<String, String>) = JSONObject()
        .put("id", id)
        .put("name", "Song $id")
        .put("album", album)
        .put(
            "artists",
            JSONArray().apply { artists.forEach { (id, name) -> put(JSONObject().put("id", id).put("name", name)) } }
        )

    @Test
    fun aLibrarySongGoesToItsAlbumAndToItsArtistOrElseTheAlbumsArtist() = runBlocking {
        assertEquals(PageKey.AlbumPage("k1"), links.album(SongRef("T", trackId = 7)))
        assertEquals(PageKey.ArtistPage("iu"), links.artist(SongRef("T", trackId = 7, artist = "IU")))
        assertEquals(
            PageKey.ArtistPage("artist-k1"),
            links.artist(SongRef("T", trackId = 7, artist = "RM (feat. eAeon)"))
        )
        assertEquals(0, spotify.apiRequests().size)
    }

    @Test
    fun aSpotifySongAsksSpotifyOnceAndOpensTheLibrarysAlbumWhenItIsTheSameRelease() = runBlocking {
        // The library's album by its barcode, which only the album's own answer has.
        val album = FakeSpotify.album("al", "In the Library (Deluxe)", upc = "0000111122223")
        spotify.albums["al"] = album to listOf(FakeSpotify.albumTrack("s1", "Song s1", 1))
        spotify.tracks["s1"] =
            track("s1", JSONObject(album.toString()).put("external_ids", JSONObject()), "ar" to "Artist")
        val song = SongRef("Song s1", spotifyUri = "spotify:track:s1", artist = "Artist")
        assertEquals(PageKey.AlbumPage("k1"), links.album(song))
        assertEquals(PageKey.SpotifyArtistPage("ar"), links.artist(song))
        assertEquals(1, spotify.requests.count { it.startsWith("GET /v1/tracks/") })

        spotify.tracks["s2"] = track("s2", FakeSpotify.album("other"), "iu-id" to "IU")
        spotify.albums["other"] = FakeSpotify.album("other") to emptyList()
        val elsewhere = SongRef("Song s2", spotifyUri = "spotify:track:s2", artist = "IU")
        assertEquals(PageKey.SpotifyAlbumPage("other"), links.album(elsewhere))
        // The library has an artist of that name: no request.
        spotify.requests.clear()
        assertEquals(PageKey.ArtistPage("iu"), links.artist(elsewhere))
        assertEquals(0, spotify.apiRequests().size)
    }

    @Test
    fun aSpotifySongsLinksAreKeptForTheNextStart() = runBlocking {
        spotify.albums["al"] = FakeSpotify.album("al") to listOf(FakeSpotify.albumTrack("s1", "Song s1", 1))
        spotify.tracks["s1"] = track("s1", FakeSpotify.album("al"), "ar" to "Artist")
        val song = SongRef("Song s1", spotifyUri = "spotify:track:s1")
        assertEquals(PageKey.SpotifyAlbumPage("al"), links.album(song))
        spotify.requests.clear()
        // The next start: new links and shelves on the same database.
        val again = SongLinks(
            library,
            SpotifyShelves(
                api,
                shelfDao,
                object : ShelfMemory {
                    override suspend fun savedAlbumsSignature() = null

                    override suspend fun setSavedAlbumsSignature(signature: String?) = Unit
                }
            ),
            api
        )
        assertEquals(PageKey.SpotifyAlbumPage("al"), again.album(song))
        assertEquals(PageKey.SpotifyArtistPage("ar"), again.artist(song))
        assertEquals(0, spotify.apiRequests().size)
    }

    @Test
    fun aKnownSpotifyArtistNeedsNoRequestAndNothingToGoToIsNull() = runBlocking {
        shelfDao.artists["f"] = SpotifyArtistEntity("f", "IVE", null, emptyList(), followedPosition = 0)
        assertEquals(
            PageKey.SpotifyArtistPage("f"),
            links.artist(SongRef("x", spotifyUri = "spotify:track:zz", artist = "ive"))
        )
        assertEquals(0, spotify.apiRequests().size)

        val nothing = SongRef("Local file in a playlist", spotifyUri = "spotify:local:a:b:c:180")
        assertFalse(links.hasAlbum(nothing))
        assertNull(links.album(nothing))
    }

    /** The listening statistics' artists outside the library: through a song of theirs, not a namesake. */
    @Test
    fun anArtistMetInPlaysIsFoundThroughTheirSongs() = runBlocking {
        shelfDao.upsertArtists(listOf(SpotifyArtistEntity("namesake", "Emp", null, emptyList(), null)))
        spotify.tracks["s1"] = track("s1", FakeSpotify.album("a"), "other" to "Someone", "emp-id" to "EMP")
        assertEquals(
            PageKey.SpotifyArtistPage("emp-id"),
            links.artistNamed("Emp", listOf("spotify:track:s1", "spotify:track:s1"))
        )
        assertEquals("kept: not asked again", 1, spotify.apiRequests().size)
        links.forgetKept()
        assertEquals(PageKey.SpotifyArtistPage("emp-id"), links.artistNamed("Emp", listOf("spotify:track:s1")))
        assertEquals(1, spotify.apiRequests().size)
        // The library's artist first; without a song of theirs, a known one of the name.
        assertEquals(PageKey.ArtistPage("iu"), links.artistNamed("IU", listOf("spotify:track:s1")))
        assertEquals(PageKey.SpotifyArtistPage("namesake"), links.artistNamed("Emp", emptyList()))
        assertNull(links.artistNamed("Nobody", emptyList()))
    }

    /** Several known artists of a name can't be told apart: none is taken, unless one is followed. */
    @Test
    fun ofSeveralKnownNamesakesOnlyAFollowedOneIsTaken() = runBlocking {
        shelfDao.upsertArtists(listOf("n1", "n2").map { SpotifyArtistEntity(it, "Emp", null, emptyList(), null) })
        assertNull(links.artistNamed("Emp", emptyList()))
        assertNull(links.artist(SongRef("x", artist = "emp")))
        shelfDao.upsertArtists(listOf(SpotifyArtistEntity("n2", "Emp", null, emptyList(), followedPosition = 0)))
        assertEquals(PageKey.SpotifyArtistPage("n2"), links.artistNamed("Emp", emptyList()))
        assertEquals(0, spotify.apiRequests().size)
    }
}
