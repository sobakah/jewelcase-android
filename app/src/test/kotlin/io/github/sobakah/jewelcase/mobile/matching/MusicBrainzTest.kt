package io.github.sobakah.jewelcase.mobile.matching

import com.sun.net.httpserver.HttpServer
import io.github.sobakah.jewelcase.mobile.library.db.MbIsrcEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbReleaseEntity
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ISRC lookup against a stand-in MusicBrainz (no network). */
class MusicBrainzTest {
    private val answers = mutableMapOf<String, ArrayDeque<Int>>()
    private val requests = mutableListOf<Pair<String, String?>>() // release, User-Agent
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/ws/2/release/") { exchange ->
            val release = exchange.requestURI.path.removePrefix("/ws/2/release/")
            requests += release to exchange.requestHeaders.getFirst("User-Agent")
            val status = answers[release]?.removeFirstOrNull() ?: 200
            val body = page ?: if (status == 200) RELEASE.toString() else "{}"
            exchange.sendResponseHeaders(status, body.length.toLong())
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        start()
    }

    /** Sent instead of a release, as a Wi-Fi's login page is. */
    private var page: String? = null
    private var now = 10_000_000_000L
    private val slept = mutableListOf<Long>()
    private val musicBrainz = MusicBrainz(
        "JewelcaseMobile/test ( https://example.invalid )",
        base = "http://127.0.0.1:${server.address.port}",
        clock = { now },
        sleep = {
            slept += it
            now += it
        }
    )

    private class MemoryStore(val wanted: List<String>) : IsrcStore {
        val saved = mutableListOf<Pair<MbReleaseEntity, List<MbIsrcEntity>>>()
        var since = 0L

        override suspend fun releasesToLookUp(since: Long): List<String> {
            this.since = since
            return wanted
        }

        override suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>) {
            saved += release to isrcs
        }
    }

    @After
    fun stop() = server.stop(0)

    @Test
    fun releaseIsrcsByDiscAndNumber() {
        // Jewelcase's test case (metadata/src/lib.rs, release_isrcs_by_disc_and_number): every
        // ISRC of a recording, once.
        assertEquals(
            listOf(Triple(1, 1, "KRA382000123"), Triple(2, 1, "GBAYE0000001"), Triple(2, 1, "GBBKS1700107")),
            MusicBrainz.parseReleaseIsrcs(RELEASE)
        )
    }

    @Test
    fun oneRequestASecondWithTheUserAgent() = runBlocking {
        val store = MemoryStore(listOf(A, B))
        val result = IsrcLookup(store, musicBrainz, clock = { now }).run()
        assertEquals(IsrcLookup.Result(releases = 2, isrcs = 6, stopped = null), result)
        assertEquals(listOf(A, B), requests.map { it.first })
        assertTrue(requests.all { it.second == "JewelcaseMobile/test ( https://example.invalid )" })
        // The second request waited for the first's second to pass.
        assertEquals(listOf(MusicBrainz.INTERVAL_MS), slept)
        assertEquals(MbIsrcEntity(A, 1, 1, "KRA382000123"), store.saved[0].second[0])
        assertTrue(store.saved.all { it.first.ok })
        // Releases looked up within half a year are left out.
        assertEquals(now - IsrcLookup.HALF_YEAR_MS - MusicBrainz.INTERVAL_MS, store.since)
    }

    @Test
    fun anUnknownReleaseIsKeptAsLookedUp() = runBlocking {
        answers[A] = ArrayDeque(listOf(404))
        val store = MemoryStore(listOf(A))
        IsrcLookup(store, musicBrainz, clock = { now }).run()
        assertEquals(listOf(MbReleaseEntity(A, now, ok = false) to emptyList<MbIsrcEntity>()), store.saved)
    }

    @Test
    fun aBusyMusicBrainzIsTriedTwiceMoreThenTheRoundStops() = runBlocking {
        answers[A] = ArrayDeque(listOf(503, 503, 503))
        val store = MemoryStore(listOf(A, B))
        val result = IsrcLookup(store, musicBrainz, clock = { now }).run()
        assertEquals(3, requests.size)
        assertEquals(0, result.releases)
        assertTrue(result.stopped != null)
        assertTrue(store.saved.isEmpty())
        // Busy, then busy again: waits growing (2 s, 4 s), each also a second after the last.
        assertEquals(listOf(2000L, 4000L), slept.filter { it > MusicBrainz.INTERVAL_MS })
    }

    @Test
    fun aBusyMomentPasses() = runBlocking {
        answers[A] = ArrayDeque(listOf(503))
        val store = MemoryStore(listOf(A))
        assertEquals(1, IsrcLookup(store, musicBrainz, clock = { now }).run().releases)
    }

    @Test
    fun valuesThatArentReleaseIdsAreNeverSent() = runBlocking {
        val store = MemoryStore(listOf("../../admin", "not-an-id"))
        assertEquals(0, IsrcLookup(store, musicBrainz, clock = { now }).run().releases)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun anAnswerThatIsntMusicBrainzsStopsTheRound() = runBlocking {
        page = "<html>Sign in to the Wi-Fi</html>"
        val store = MemoryStore(listOf(A, B))
        val result = IsrcLookup(store, musicBrainz, clock = { now }).run()
        assertTrue(result.stopped != null)
        assertTrue(store.saved.isEmpty())
    }

    private companion object {
        const val A = "11111111-2222-3333-4444-555555555555"
        const val B = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val RELEASE = JSONObject(
            """
            {"media": [
              {"position": 1, "tracks": [
                {"position": 1, "number": "A1", "recording": {"isrcs": ["kra382000123", "USX1"]}},
                {"position": 2, "recording": {"isrcs": []}}
              ]},
              {"position": 2, "tracks": [
                {"position": 1, "recording": {"isrcs": ["GBAYE0000001", "GBBKS1700107", "gbaye0000001"]}}
              ]}
            ]}
            """
        )
    }
}
