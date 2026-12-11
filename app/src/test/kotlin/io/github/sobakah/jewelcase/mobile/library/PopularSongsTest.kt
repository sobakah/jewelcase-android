package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.DeezerArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.DeezerPopularEntity
import io.github.sobakah.jewelcase.mobile.library.db.DeezerSpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.PopularDao
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.matching.MatchStore
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySong
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** Artist pages' popular songs from Deezer (Jewelcase's `popular_songs` and `find_song`). */
class PopularSongsTest {
    private var now = 1_000_000_000L
    private val deezer = FakeDeezer()
    private val store = FakeStore()
    private val spotify = mutableMapOf<String, List<SpotifySong>>()
    private val searches = mutableListOf<String>()
    private val matcher = Matcher(
        object : MatchStore {
            override suspend fun matchSongs() = emptyList<MatchSongRow>()

            override suspend fun remoteSongs() = emptyList<RemoteSongRow>()

            override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) = Unit
        }
    )
    private val popular = PopularSongs(
        deezer,
        store,
        searchSpotify = { query ->
            searches += query
            spotify[query].orEmpty()
        },
        compare = matcher::compare,
        clock = { now },
        sleep = { now += it }
    )
    private val adele = PopularSongs.Artist(PopularSongs.keyFor(null, "Adele"), "Adele", listOf("25"), emptyList())

    private fun top(vararg titles: String) = JSONObject().put(
        "data",
        org.json.JSONArray().apply {
            titles.forEachIndexed { i, title ->
                put(
                    JSONObject().put("id", 100 + i).put("title", title).put("duration", 200)
                        .put("artist", JSONObject().put("name", "Adele"))
                        .put("album", JSONObject().put("title", "25").put("cover_medium", "https://e/$i.jpg"))
                )
            }
        }
    ).toString()

    private fun song(
        uri: String,
        title: String,
        isrc: String? = null,
        artist: String = "Adele",
        ms: Long = 200_000,
        album: String = "25"
    ) = SpotifySong(uri, title, listOf(artist), album, ms, isrc, null, isLocal = false, isPlayable = true)

    @Test
    fun theTopListIsKeptADayAndOnWhileDeezerRefuses() = runBlocking {
        deezer.searches["Adele"] = """{"data": [{"id": 7, "name": "Adele", "nb_fan": 10}]}"""
        deezer.tops[7] = top("Hello", "Skyfall")

        val first = popular.deezerTop(adele)
        assertEquals(listOf("Hello", "Skyfall"), first.map { it.title })
        assertEquals(DeezerSong(100, "Hello", "Adele", "25", 200_000, "https://e/0.jpg"), first.first())
        assertEquals(listOf("search Adele", "top 7"), deezer.requests)

        // Within a day: as kept, no request; the artist is kept for good.
        now += PopularSongs.TOP_KEPT_MS - 1
        assertEquals(first, popular.deezerTop(adele))
        assertEquals(2, deezer.requests.size)

        // After a day: asked again; Deezer refusing, the list from before.
        now += 2
        deezer.refuse = true
        assertEquals(first, popular.deezerTop(adele))
        assertEquals(listOf("search Adele", "top 7", "top 7"), deezer.requests)
    }

    @Test
    fun withNothingKeptDeezerRefusingIsAnError() {
        deezer.refuse = true
        assertThrows(IOException::class.java) { runBlocking { popular.deezerTop(adele) } }
        // Nothing was kept: asked again next time.
        assertNull(store.artists[adele.key])
    }

    /** On a Spotify artist's first visit their releases are still being read: their barcodes count. */
    @Test
    fun aSpotifyArtistWaitsForTheirReleases() = runBlocking {
        val asked = MutableStateFlow(false)
        var releases = emptyList<SpotifyAlbumEntity>()
        val artist = async { PopularSongs.spotifyArtist("spotifyId", "Adele", asked) { releases } }
        yield()
        assertFalse(artist.isCompleted)
        releases = listOf(
            SpotifyAlbumEntity(
                "a", "25",
                listOf(
                    "Adele"
                ),
                listOf("spotifyId"), 2015, "album", 11, null, null, "0886445", null
            )
        )
        asked.value = true
        val found = artist.await()
        assertEquals(listOf("0886445"), found.upcs)
        assertEquals(listOf("25"), found.titles)
    }

    @Test
    fun theArtistIsFoundByABarcodeFirst() = runBlocking {
        // The first barcode isn't on Deezer; the second's album names them among its artists.
        deezer.albumsByUpc["2"] = """{"artist": {"id": 1, "name": "Various"},
            "contributors": [{"id": 9, "name": "adele"}]}"""
        deezer.tops[9] = top("Hello")
        val artist = adele.copy(key = "spotifyId", upcs = listOf("1", "2", "2"))
        assertEquals(listOf("Hello"), popular.deezerTop(artist).map { it.title })
        assertEquals(listOf("upc 1", "upc 2", "top 9"), deezer.requests)
        assertEquals(9L, store.artists["spotifyId"]?.deezerId)
    }

    @Test
    fun ofTwoOfTheNameTheOneWithTheirAlbumsAndAMissIsKeptAWeek() = runBlocking {
        deezer.searches["Adele"] = """{"data": [{"id": 1, "name": "Adele", "nb_fan": 5},
            {"id": 2, "name": "Adele", "nb_fan": 6}]}"""
        deezer.albums[2] = """{"data": [{"title": "25 (Deluxe)"}]}"""
        deezer.tops[2] = top("Hello")
        assertEquals(listOf("Hello"), popular.deezerTop(adele).map { it.title })
        assertEquals(2L, store.artists[adele.key]?.deezerId)

        // Without albums to compare, neither is clearly theirs: none, kept a week.
        val other = PopularSongs.Artist("name:other", "Adele", emptyList(), emptyList())
        deezer.requests.clear()
        assertEquals(emptyList<DeezerSong>(), popular.deezerTop(other))
        assertEquals(listOf("search Adele"), deezer.requests)
        now += PopularSongs.MISS_KEPT_MS - 1
        assertEquals(emptyList<DeezerSong>(), popular.deezerTop(other))
        assertEquals(1, deezer.requests.size)
        now += 2
        popular.deezerTop(other)
        assertEquals(2, deezer.requests.size)
    }

    @Test
    fun aSongIsFoundOnSpotifyByItsIsrcAndKept() = runBlocking {
        val hello = DeezerSong(100, "Hello", "Adele", "25", 200_000, null)
        deezer.isrcs[100] = "GBBKS1500214"
        spotify["isrc:GBBKS1500214"] = listOf(song("spotify:track:h", "Hello", "GBBKS1500214"))

        val found = popular.findOnSpotify(hello)
        assertEquals("spotify:track:h", found?.uri)
        // Sure by its ISRC: no other search.
        assertEquals(listOf("isrc:GBBKS1500214"), searches)
        assertEquals(mapOf(100L to found), popular.foundBefore(listOf(hello)))

        // Again: as kept, nothing asked.
        assertEquals(found, popular.findOnSpotify(hello))
        assertEquals(1, searches.size)
        assertEquals(listOf("track 100"), deezer.requests)
    }

    /** Jewelcase's queries: the title without featured artists, the credit's first name. */
    @Test
    fun theSearchLeavesOutWhoIsFeatured() = runBlocking {
        val song = DeezerSong(102, "Wildflower (with youjeen)", "RM, youjeen", "Indigo", 273_000, null)
        deezer.refuse = true
        spotify["track:Wildflower artist:RM"] =
            listOf(song("spotify:track:w", "Wildflower (with youjeen)", artist = "RM", ms = 273_000, album = "Indigo"))
        assertEquals("spotify:track:w", popular.findOnSpotify(song)?.uri)
        assertEquals(listOf("track:Wildflower artist:RM"), searches)
    }

    @Test
    fun withoutItsIsrcTheSearchGoesByTitleAndArtistAndAMissIsntKept() = runBlocking {
        val skyfall = DeezerSong(101, "Skyfall", "Adele", "Skyfall", 286_000, null)
        // Deezer can't be asked for the ISRC; another artist's song of the title isn't it.
        deezer.refuse = true
        spotify["Skyfall"] =
            listOf(song("spotify:track:other", "Skyfall", artist = "Someone", ms = 180_000, album = "X"))
        assertNull(popular.findOnSpotify(skyfall))
        assertEquals(listOf("track:Skyfall artist:Adele", "Skyfall Adele", "Skyfall"), searches)
        assertEquals(emptyMap<Long, Any>(), popular.foundBefore(listOf(skyfall)))

        // Asked again; now the closer in length of two that match.
        searches.clear()
        spotify["Skyfall Adele"] = listOf(
            song("spotify:track:far", "Skyfall", ms = 296_000),
            song("spotify:track:near", "Skyfall", ms = 287_000)
        )
        assertEquals("spotify:track:near", popular.findOnSpotify(skyfall)?.uri)
    }

    @Test
    fun topListsAreReadAndKeptAsDeezerSendsThem() {
        val songs = DeezerTop.parse(
            JSONObject(
                """{"data": [{"id": 3, "title": "Hello (Live)", "duration": 295, "artist": {"name": "Adele"},
                "album": {"title": null}}, {"title": "no id"}]}"""
            )
        )
        assertEquals(listOf(DeezerSong(3, "Hello (Live)", "Adele", null, 295_000, null)), songs)
        assertEquals(songs, DeezerTop.fromJson(DeezerTop.toJson(songs)))
        assertEquals("X", DeezerTop.isrc(JSONObject("""{"isrc": "X"}""")))
        assertNull(DeezerTop.artistInAlbum(JSONObject("""{"artist": {"id": 1, "name": "Other"}}"""), "Adele"))
    }

    private class FakeDeezer : DeezerSource {
        val searches = mutableMapOf<String, String>()
        val albums = mutableMapOf<Long, String>()
        val albumsByUpc = mutableMapOf<String, String>()
        val tops = mutableMapOf<Long, String>()
        val isrcs = mutableMapOf<Long, String>()
        val requests = mutableListOf<String>()
        var refuse = false

        private fun answer(request: String, json: () -> String): JSONObject {
            requests += request
            if (refuse) throw Deezer.Refused("Quota limit exceeded")
            return JSONObject(json())
        }

        override fun searchArtists(name: String) = answer("search $name") { searches[name] ?: """{"data": []}""" }

        override fun artistAlbums(id: Long) = answer("albums $id") { albums[id] ?: """{"data": []}""" }

        override fun artistTop(id: Long, limit: Int) = answer("top $id") { tops[id] ?: """{"data": []}""" }

        override fun track(id: Long) = answer("track $id") { JSONObject().put("isrc", isrcs[id]).toString() }

        override fun albumByUpc(upc: String) = answer("upc $upc") {
            albumsByUpc[upc] ?: throw Deezer.NotFound("no data")
        }
    }

    private class FakeStore : PopularDao {
        val artists = mutableMapOf<String, DeezerArtistEntity>()
        val tops = mutableMapOf<Long, DeezerPopularEntity>()
        val found = mutableMapOf<Long, DeezerSpotifyMatchEntity>()

        override suspend fun deezerArtist(key: String) = artists[key]

        override suspend fun saveDeezerArtist(artist: DeezerArtistEntity) {
            artists[artist.key] = artist
        }

        override suspend fun top(deezerArtistId: Long) = tops[deezerArtistId]

        override suspend fun saveTop(top: DeezerPopularEntity) {
            tops[top.deezerArtistId] = top
        }

        override suspend fun matches(deezerSongIds: List<Long>) = deezerSongIds.mapNotNull(found::get)

        override suspend fun saveMatch(match: DeezerSpotifyMatchEntity) {
            found[match.deezerSongId] = match
        }
    }
}
