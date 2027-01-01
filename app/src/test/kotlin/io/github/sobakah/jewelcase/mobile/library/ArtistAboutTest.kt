package io.github.sobakah.jewelcase.mobile.library

import com.sun.net.httpserver.HttpServer
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAboutEntity
import io.github.sobakah.jewelcase.mobile.matching.MusicBrainz
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An artist's text and links: Jewelcase's parsers' test cases (`metadata/src/lib.rs`), and the lookup against a stand-in. */
class ArtistAboutTest {
    @Test
    fun wikipediaTitlesAreOnePathSegment() {
        assertEquals("AC%2FDC", AboutParse.pathSegment("AC/DC"))
        assertEquals("Stray_Kids", AboutParse.pathSegment("Stray_Kids"))
        assertEquals("BTS_%28band%29", AboutParse.pathSegment("BTS_(band)"))
        assertEquals("Bj%C3%B6rk", AboutParse.pathSegment("Bj%C3%B6rk"))
        assertEquals("Bj%C3%B6rk", AboutParse.pathSegment("Björk"))
    }

    @Test
    fun releaseCreditMatching() {
        val release = JSONObject(
            """{"artist-credit": [
            {"name": "Get Well Soon", "artist": {"id": "gws", "name": "Get Well Soon"}, "joinphrase": " & "},
            {"name": "Kat Frankie", "artist": {"id": "kf", "name": "Kat Frankie"}}]}"""
        )
        assertEquals("kf", AboutParse.artistFromRelease(release, "kat frankie"))
        assertNull(AboutParse.artistFromRelease(release, "Someone"))
        val single = JSONObject("""{"artist-credit": [{"name": "BTS", "artist": {"id": "bts", "name": "BTS"}}]}""")
        assertEquals("bts", AboutParse.artistFromRelease(single, "방탄소년단"))
    }

    @Test
    fun wikidataSearchTakesOnlyASingleHit() {
        assertEquals(
            "Q62396954",
            AboutParse.wikidataSearch(JSONObject("""{"query": {"search": [{"title": "Q62396954"}]}}"""))
        )
        assertNull(
            AboutParse.wikidataSearch(JSONObject("""{"query": {"search": [{"title": "Q1"}, {"title": "Q2"}]}}"""))
        )
        assertNull(AboutParse.wikidataSearch(JSONObject("""{"query": {"search": []}}""")))
    }

    @Test
    fun onlyConfidentSearchResultsAreAccepted() {
        fun c(mbid: String, name: String, score: Int, other: List<String> = emptyList()) =
            AboutParse.Candidate(mbid, name, score, other)
        assertEquals("a", AboutParse.pick("Adele", listOf(c("a", "Adele", 100), c("b", "Adele Givens", 60))))
        assertEquals("n1", AboutParse.pick("Nirvana", listOf(c("n1", "Nirvana", 100), c("n2", "Nirvana", 100))))
        assertEquals(
            "ku",
            AboutParse.pick("kensuke ushio", listOf(c("ku", "牛尾憲輔", 100, listOf(AboutParse.unsort("Ushio, Kensuke")))))
        )
        assertNull(AboutParse.pick("Adele", listOf(c("x", "Adelle", 90))))
        assertNull(AboutParse.pick("Nobody", emptyList()))
    }

    @Test
    fun musicBrainzLinks() {
        val artist = JSONObject(
            """{"relations": [
            {"type": "wikidata", "url": {"resource": "https://www.wikidata.org/wiki/Q13580495"}},
            {"type": "free streaming", "url": {"resource": "https://open.spotify.com/artist/3Nrfpe0tUJi4K4DXYWgMUX?si=x"}},
            {"type": "official homepage", "url": {"resource": "https://ibighit.com/bts"}},
            {"type": "official homepage", "ended": true, "url": {"resource": "https://old.example"}}]}"""
        )
        assertEquals(
            AboutParse.Links(
                wikidataId = "Q13580495",
                spotifyId = "3Nrfpe0tUJi4K4DXYWgMUX",
                website = "https://ibighit.com/bts"
            ),
            AboutParse.artistLinks(artist)
        )
    }

    @Test
    fun wikidataEntityInTheLanguageElseEnglish() {
        val json = JSONObject(
            """{"entities": {"Q1": {
            "claims": {"P1902": [{"mainsnak": {"datavalue": {"value": "spotify-id"}}}],
                       "P434": [{"mainsnak": {"datavalue": {"value": "mb-id"}}}]},
            "sitelinks": {"enwiki": {"title": "BTS (band)", "url": "https://en.wikipedia.org/wiki/BTS_(band)"},
                          "kowiki": {"title": "방탄소년단"}}}}}"""
        )
        assertEquals(
            AboutParse.Wikidata("spotify-id", "mb-id", "https://ko.wikipedia.org/wiki/방탄소년단"),
            AboutParse.wikidata(json, "Q1", "ko")
        )
        assertEquals("https://en.wikipedia.org/wiki/BTS_(band)", AboutParse.wikidata(json, "Q1", "de")?.wikipediaUrl)
    }

    // The lookup, against a stand-in for MusicBrainz, Wikidata and Wikipedia ------------------

    private val asked = CopyOnWriteArrayList<String>()

    /** Set: Wikipedia's summary waits for it ([summaryAsked] says it was asked). */
    @Volatile private var summaryHeld: CountDownLatch? = null
    private val summaryAsked = CountDownLatch(1)

    /** Wikipedia answers 500 for the summary. */
    @Volatile private var summaryFails = false
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val uri = exchange.requestURI
            asked += uri.path + (uri.rawQuery?.let { "?$it" } ?: "")
            val body = when {
                uri.path == "/ws/2/artist" && "Die+Band" in uri.query ->
                    """{"artists": [{"id": "$MBID", "name": "Die Band", "score": 100}]}"""

                uri.path == "/ws/2/artist/$MBID" ->
                    """{"relations": [
                    {"type": "official homepage", "url": {"resource": "https://example.org"}}]}"""

                // MusicBrainz has no Wikidata link: Wikidata is searched by its P434.
                uri.path == "/w/api.php" && "P434" in uri.query -> """{"query": {"search": [{"title": "Q5"}]}}"""

                uri.path == "/w/api.php" && "P1902" in uri.query -> """{"query": {"search": [{"title": "Q5"}]}}"""

                uri.path == "/wiki/Special:EntityData/Q5.json" ->
                    """{"entities": {"Q5": {
                    "claims": {"P1902": [{"mainsnak": {"datavalue": {"value": "sp1"}}}],
                               "P434": [{"mainsnak": {"datavalue": {"value": "$MBID"}}}]},
                    "sitelinks": {"dewiki": {"url": "https://de.wikipedia.org/wiki/Die_Band"}}}}}"""

                uri.path == "/wikipedia/de.wikipedia.org/api/rest_v1/page/summary/Die_Band" -> {
                    summaryAsked.countDown()
                    summaryHeld?.await(10, TimeUnit.SECONDS)
                    if (summaryFails) "" else """{"extract": "Eine Band."}"""
                }

                else -> null
            }
            val bytes = (body?.ifEmpty { "{}" } ?: "{}").toByteArray()
            val status = when (body) {
                null -> 404
                "" -> 500
                else -> 200
            }
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        // Requests that wait for [summaryHeld] mustn't hold up the others.
        executor = java.util.concurrent.Executors.newCachedThreadPool()
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private var now = 1_000_000_000L
    private val musicBrainz = MusicBrainz("test", base = base, clock = { now }, sleep = { now += it })
    private val wikimedia = Wikimedia("test", wikidata = base, wikipedia = { "$base/wikipedia/$it" })

    /** The app's scope: lookups outlive the page that asked. */
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun lookup(store: AboutStore) =
        ArtistAboutLookup(store, musicBrainz, wikimedia, app, clock = { now }, log = {})

    private class Memory : AboutStore {
        val kept = ConcurrentHashMap<String, ArtistAboutEntity>()

        override suspend fun aboutNow(key: String) = kept[key]

        override suspend fun saveAbout(about: ArtistAboutEntity) {
            // As Room's: a cancelled coroutine doesn't get to write.
            yield()
            kept[about.key] = about
        }
    }

    @After
    fun stop() {
        summaryHeld?.countDown()
        app.cancel()
        server.stop(0)
    }

    @Test
    fun aLibraryArtistByTheTagsMbidWithLinksAndText() = runBlocking {
        val store = Memory()
        val lookup = lookup(store)
        val about = lookup.about(AboutQuery("library:x", "Die Band", mbid = MBID), "de")
        assertEquals(MBID, about.mbid)
        assertEquals("Q5", about.wikidataId)
        assertEquals("sp1", about.spotifyId)
        assertEquals("https://example.org", about.website)
        assertEquals("https://de.wikipedia.org/wiki/Die_Band", about.wikipediaUrl)
        assertEquals("Eine Band.", about.bio)
        // Kept: asked again only after 30 days, or with force.
        val before = asked.size
        lookup.about(AboutQuery("library:x", "Die Band", mbid = MBID), "de")
        assertEquals(before, asked.size)
        lookup.about(AboutQuery("library:x", "Die Band", mbid = MBID), "de", force = true)
        assertEquals(true, asked.size > before)
    }

    @Test
    fun aSpotifyArtistThroughWikidata() = runBlocking {
        val about = lookup(Memory()).about(AboutQuery("spotify:sp1", "Die Band", spotifyId = "sp1"), "de")
        // Wikidata's P434 gives the MBID, so MusicBrainz isn't searched.
        assertEquals(MBID, about.mbid)
        assertEquals("https://example.org", about.website)
        assertEquals("Eine Band.", about.bio)
        assertEquals(false, asked.any { it.startsWith("/ws/2/artist?") })
    }

    @Test
    fun nothingFoundIsKeptAWeek() = runBlocking {
        val store = Memory()
        val lookup = lookup(store)
        val about = lookup.about(AboutQuery("library:y", "Nobody"), "de")
        assertNull(about.mbid)
        val before = asked.size
        now += ArtistAboutLookup.MISSED_MS - 1
        lookup.about(AboutQuery("library:y", "Nobody"), "de")
        assertEquals(before, asked.size)
        now += 2
        lookup.about(AboutQuery("library:y", "Nobody"), "de")
        assertEquals(true, asked.size > before)
    }

    @Test
    fun aLookupGoesOnWhenThePageCloses() = runBlocking {
        val store = Memory()
        val lookup = lookup(store)
        val held = CountDownLatch(1).also { summaryHeld = it }
        // The page asks, then closes while Wikipedia is being asked.
        val page = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        page.launch { lookup.about(AboutQuery("library:x", "Die Band", mbid = MBID), "de") }
        assertTrue(summaryAsked.await(10, TimeUnit.SECONDS))
        page.cancel()
        held.countDown()
        withTimeout(10_000) { while (store.kept["library:x"] == null) delay(20) }
        assertEquals("Eine Band.", store.kept["library:x"]?.bio)
    }

    @Test
    fun twoPagesShareOneLookup() = runBlocking {
        val lookup = lookup(Memory())
        val held = CountDownLatch(1).also { summaryHeld = it }
        val query = AboutQuery("library:x", "Die Band", mbid = MBID)
        val first = async(Dispatchers.IO) { lookup.about(query, "de") }
        assertTrue(summaryAsked.await(10, TimeUnit.SECONDS))
        // Undispatched, so it has joined the running lookup before that one may end.
        val second = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            lookup.about(query, "de", force = true)
        }
        held.countDown()
        val found = listOf(first, second).awaitAll()
        assertEquals(listOf("Eine Band.", "Eine Band."), found.map { it.bio })
        assertEquals(1, asked.count { it.startsWith("/ws/2/artist/$MBID") })
    }

    /** A month without the text because Wikipedia was away for a moment. */
    @Test
    fun whatWasKnownStaysWhileWikipediaDoesntAnswerAndItsAskedAgainTheNextDay() = runBlocking {
        val store = Memory()
        val lookup = lookup(store)
        val query = AboutQuery("library:x", "Die Band", mbid = MBID)
        lookup.about(query, "de")
        now += ArtistAboutLookup.FOUND_MS
        summaryFails = true
        assertEquals("Eine Band.", lookup.about(query, "de").bio)
        // Another artist's text isn't kept.
        val other = store.kept.getValue("library:x").copy(mbid = "other", checkedAt = 0)
        store.kept["library:x"] = other
        assertNull(lookup.about(query, "de").bio)
        summaryFails = false
        now += ArtistAboutLookup.INCOMPLETE_MS - 1
        assertNull(lookup.about(query, "de").bio)
        now += 1
        assertEquals("Eine Band.", lookup.about(query, "de").bio)
    }

    /** A mistyped or deleted ID in the tags: they're found by name, as without one. */
    @Test
    fun anIdMusicBrainzRefusesIsPassedOver() = runBlocking {
        val about = lookup(Memory()).about(AboutQuery("library:z", "Die Band", mbid = WRONG_MBID), "de")
        assertEquals(MBID, about.mbid)
        assertEquals("https://example.org", about.website)
        assertEquals("Eine Band.", about.bio)
    }

    @Test
    fun aMergedWikidataItemIsFoundUnderItsNewId() {
        val json = JSONObject(
            """{"entities": {"Q2": {"sitelinks": {"enwiki": {"url": "https://en.wikipedia.org/wiki/A"}}}}}"""
        )
        assertEquals("https://en.wikipedia.org/wiki/A", AboutParse.wikidata(json, "Q1", "de")?.wikipediaUrl)
    }

    @Test
    fun aWikipediaFailureKeepsWhatWasFound() = runBlocking {
        summaryFails = true
        val store = Memory()
        val about = lookup(store).about(AboutQuery("library:x", "Die Band", mbid = MBID), "de")
        assertEquals(MBID, about.mbid)
        assertEquals("https://example.org", about.website)
        assertEquals("https://de.wikipedia.org/wiki/Die_Band", about.wikipediaUrl)
        assertNull(about.bio)
        assertEquals(about, store.kept["library:x"])
    }

    private companion object {
        const val MBID = "0383dadf-2a4e-4d10-a46a-e9e041da8eb3"
        const val WRONG_MBID = "00000000-2a4e-4d10-a46a-e9e041da8eb3"
    }
}
