package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistPictureEntity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Jewelcase's Deezer choice (its test `deezer_artists_are_matched_by_name_and_albums`), and the lookup's rules. */
class ArtistPicturesTest {
    @Test
    fun deezerArtistsAreMatchedByNameAndAlbums() {
        val search = JSONObject(
            """{"data": [
            {"id": 1, "name": "Stray Kids", "nb_fan": 1000000, "picture_xl": "https://cdn/images/artist/aaa/1000x1000.jpg"},
            {"id": 2, "name": "Stray Kids (스트레이 키즈)", "nb_fan": 1700, "picture_xl": "https://cdn/images/artist/bbb/1000x1000.jpg"},
            {"id": 3, "name": "stray kids", "nb_fan": 300, "picture_xl": "https://cdn/images/artist/ccc/1000x1000.jpg"},
            {"id": 4, "name": "Stray Kids", "nb_fan": 5, "picture_xl": "https://cdn/images/artist//1000x1000.jpg"}
            ]}"""
        )
        val found = DeezerPick.withPictures(search, "Stray Kids")
        // Exact names only, and only with a picture.
        assertEquals(listOf(1L, 3L), found.map { it.id })

        val wanted = listOf(DeezerPick.albumKey("ODDINARY"), DeezerPick.albumKey("5-STAR (Deluxe)"))
        val real = JSONObject("""{"data": [{"title": "5-STAR"}, {"title": "THE SOUND"}]}""")
        val other = JSONObject("""{"data": [{"title": "Dejavu"}]}""")
        assertEquals(1, DeezerPick.albumOverlap(real, wanted))
        assertEquals(0, DeezerPick.albumOverlap(other, wanted))

        val (big, small) = found
        // Shared albums decide, even against fame.
        assertEquals(3L, DeezerPick.pick(listOf(0 to big, 1 to small))?.id)
        // None shared: the far better known one.
        assertEquals(1L, DeezerPick.pick(listOf(0 to big, 0 to small))?.id)
        // None shared, both alike: neither.
        assertNull(DeezerPick.pick(listOf(0 to small, 0 to small.copy(fans = 250))))
        // The only one of that name.
        assertEquals(3L, DeezerPick.pick(listOf(0 to small))?.id)
    }

    @Test
    fun albumKeysDropAdditionsAndPunctuation() {
        assertEquals("5star", DeezerPick.albumKey("5-STAR (Deluxe) [2023]"))
        assertEquals("樂star", DeezerPick.albumKey("樂-STAR"))
        assertEquals("ⅳ", DeezerPick.albumKey("Ⅳ"))
    }

    private class FakeDeezer : DeezerSource {
        val searches = mutableMapOf<String, String>()
        val albums = mutableMapOf<Long, String>()
        val requests: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        var refuse = false

        /** Runs as a search is answered (on Deezer's thread): to hold one. */
        var answering: (String) -> Unit = {}

        override fun searchArtists(name: String): JSONObject {
            requests += "search $name"
            answering(name)
            if (refuse) throw Deezer.Refused("Quota limit exceeded")
            return JSONObject(searches[name] ?: """{"data": []}""")
        }

        override fun artistAlbums(id: Long): JSONObject {
            requests += "albums $id"
            return JSONObject(albums[id] ?: """{"data": []}""")
        }

        override fun artistTop(id: Long, limit: Int) = throw UnsupportedOperationException()

        override fun track(id: Long) = throw UnsupportedOperationException()

        override fun albumByUpc(upc: String) = throw UnsupportedOperationException()
    }

    private class FakeStore(val artists: List<ArtistEntity>) : ArtistPictureStore {
        val entries = mutableMapOf<String, ArtistPictureEntity>()
        val spotify = mutableSetOf<String>()
        val titles = mutableMapOf<String, List<String>>()

        override suspend fun entry(artistKey: String) = entries[artistKey]

        override suspend fun save(picture: ArtistPictureEntity) {
            entries[picture.artistKey] = picture
        }

        override suspend fun hasSpotifyPicture(name: String) = name in spotify

        override suspend fun delete(artistKey: String) {
            entries.remove(artistKey)
        }

        override suspend fun artistsWithoutPicture(foundBefore: Long, missedBefore: Long) = artists.filter { a ->
            a.name !in spotify && entries[a.key]?.pinned != true &&
                entries[a.key].let {
                    it == null || (it.url != null && it.checkedAt < foundBefore) ||
                        (it.url == null && it.checkedAt < missedBefore)
                }
        }

        override suspend fun albumTitles(artistKey: String) = titles[artistKey].orEmpty()
    }

    private fun artist(name: String) = ArtistEntity("name:${name.lowercase()}", name, name.lowercase())

    private val deezer = FakeDeezer()
    private var now = 1_000_000_000_000L
    private val waits = mutableListOf<Long>()
    private var online = true

    private fun pictures(store: FakeStore) = ArtistPictures(deezer, store, { online }, { now }, {
        waits += it
        now += it
    })

    private fun one(id: Long, name: String, fans: Long) =
        """{"id": $id, "name": "$name", "nb_fan": $fans, "picture_xl": "https://cdn/images/artist/$id/1000x1000.jpg"}"""

    @Test
    fun theListIsAskedOnceARunAtOneRequestASecondAndKept() = runBlocking {
        val ive = artist("IVE")
        val known = artist("Known")
        val nobody = artist("Nobody")
        val store = FakeStore(listOf(ive, known, nobody))
        store.spotify += "Known"
        deezer.searches["IVE"] = """{"data": [${one(10, "IVE", 50)}, ${one(11, "IVE", 40)}]}"""
        deezer.albums[11] = """{"data": [{"title": "I've IVE"}]}"""
        store.titles[ive.key] = listOf("I've IVE")
        val pictures = pictures(store)

        pictures.lookUpAll()
        // Two of the name: both compared by albums; the one with the library's album wins.
        assertEquals("https://cdn/images/artist/11/1000x1000.jpg", store.entries[ive.key]?.url)
        assertEquals("deezer", store.entries[ive.key]?.source)
        // A followed Spotify artist's picture: Deezer isn't asked.
        assertNull(store.entries[known.key])
        // Not found: kept as a miss.
        assertEquals(true, store.entries.containsKey(nobody.key) && store.entries[nobody.key]?.url == null)
        assertEquals(listOf("search IVE", "albums 10", "albums 11", "search Nobody"), deezer.requests)
        assertEquals(listOf(1_000L, 1_000L, 1_000L), waits)

        // Once while the app runs; an artist page within the week asks nothing either.
        deezer.requests.clear()
        pictures.lookUpAll()
        pictures.lookUp(nobody)
        assertEquals(emptyList<String>(), deezer.requests)

        // A miss is asked again after a week, a found one after 30 days.
        now += ArtistPictures.MISS_KEPT_MS
        pictures.lookUp(nobody)
        pictures.lookUp(ive)
        assertEquals(listOf("search Nobody"), deezer.requests)
    }

    @Test
    fun aPageOpenedDuringTheListsRoundIsLookedUpNext() = runBlocking {
        val a = artist("A")
        val b = artist("B")
        val page = artist("Page")
        val store = FakeStore(listOf(a, b))
        val pictures = pictures(store)
        val asked = CountDownLatch(1)
        val release = CountDownLatch(1)
        deezer.answering = { name ->
            if (name == "A") {
                asked.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        val round = launch(Dispatchers.Default) { pictures.lookUpAll() }
        withContext(Dispatchers.IO) { asked.await(10, TimeUnit.SECONDS) }
        // Opened while A is asked: it waits for A, not for the whole list.
        val opened = launch(start = CoroutineStart.UNDISPATCHED) { pictures.lookUp(page) }
        release.countDown()
        round.join()
        opened.join()
        assertEquals(listOf("search A", "search Page", "search B"), deezer.requests.toList())
        // Each looked up once: the round doesn't ask again for what the page asked.
        assertEquals(setOf(a.key, b.key, page.key), store.entries.keys)
    }

    @Test
    fun afterDeezerRefusesNothingForAnHourAndNothingWhileOffline() = runBlocking {
        val a = artist("A")
        val b = artist("B")
        val store = FakeStore(listOf(a, b))
        val pictures = pictures(store)
        online = false
        pictures.lookUpAll()
        pictures.lookUp(a)
        assertEquals(emptyList<String>(), deezer.requests)

        online = true
        deezer.refuse = true
        pictures.lookUpAll()
        assertEquals(listOf("search A"), deezer.requests)
        assertNull(store.entries[a.key])

        deezer.refuse = false
        now += ArtistPictures.PAUSE_MS - 10_000
        pictures.lookUp(b)
        assertEquals(1, deezer.requests.size)
        now += 10_000
        pictures.lookUpAll()
        assertEquals(listOf("search A", "search A", "search B"), deezer.requests)
    }

    @Test
    fun aChosenPictureIsKeptUntilResetAndCandidatesAreBestKnownFirst() = runBlocking {
        val ive = artist("IVE")
        val store = FakeStore(listOf(ive))
        deezer.searches["IVE"] = """{"data": [${one(10, "IVE", 50)}, ${one(11, "IVE", 4000)}, ${one(12, "Ivy", 9)}]}"""
        val pictures = pictures(store)

        assertEquals(listOf(11L, 10L), pictures.candidates(ive)?.map { it.id })
        pictures.pin(ive.key, "file:///own.jpg", "own")
        deezer.requests.clear()
        // Chosen: never looked up again, not even when due.
        now += ArtistPictures.FOUND_KEPT_MS
        pictures.lookUpAll()
        pictures.lookUp(ive)
        assertEquals(emptyList<String>(), deezer.requests)
        assertEquals("file:///own.jpg", store.entries[ive.key]?.url)

        // Automatic again: looked up at once.
        pictures.reset(ive)
        assertEquals(listOf("search IVE"), deezer.requests)
        assertEquals(false, store.entries[ive.key]?.pinned)

        online = false
        assertNull(pictures.candidates(ive))
    }
}
