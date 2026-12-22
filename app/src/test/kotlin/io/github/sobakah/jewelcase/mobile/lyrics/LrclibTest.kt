package io.github.sobakah.jewelcase.mobile.lyrics

import com.sun.net.httpserver.HttpServer
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** LRCLIB's rules (Jewelcase's `app/src/lrclib.rs`) against a stand-in server (no network). */
class LrclibTest {
    /** The lyrics the stand-in has, by "title|album" ("title|" without the album). */
    private val known = mutableMapOf<String, String>()
    private val asked = mutableListOf<Map<String, String>>()
    private var userAgent: String? = null
    private var beforeAnswer: () -> Unit = {}
    private var busy: Pair<Int, String?>? = null

    /** `/api/search`'s answer (a JSON array), and what was searched for. */
    private var versions = "[]"
    private var searchBusy = false
    private val searched = mutableListOf<Map<String, String>>()

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/get") { exchange ->
            val query = exchange.requestURI.rawQuery.split('&').associate {
                val (k, v) = it.split('=', limit = 2)
                k to URLDecoder.decode(v, "UTF-8")
            }
            asked += query
            beforeAnswer()
            userAgent = exchange.requestHeaders.getFirst("User-Agent")
            val interrupt = busy
            val body = known["${query["track_name"]}|${query["album_name"].orEmpty()}"]
            val status = interrupt?.first ?: if (body != null) 200 else 404
            interrupt?.second?.let { exchange.responseHeaders.add("Retry-After", it) }
            val bytes = (body ?: """{"code":404,"name":"TrackNotFound"}""").toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        createContext("/api/search") { exchange ->
            searched += exchange.requestURI.rawQuery.split('&').associate {
                val (k, v) = it.split('=', limit = 2)
                k to URLDecoder.decode(v, "UTF-8")
            }
            val bytes = versions.toByteArray()
            exchange.sendResponseHeaders(if (searchBusy) 429 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    private val stored = mutableMapOf<String, OnlineLyricsEntity>()
    private val store = object : OnlineLyricsStore {
        override suspend fun onlineLyrics(uri: String) = stored[uri]

        override suspend fun saveOnlineLyrics(lyrics: OnlineLyricsEntity) {
            stored[lyrics.uri] = lyrics
        }
    }
    private var now = 1_000_000_000_000L
    private var enabled = true
    private val lyrics = SpotifyLyrics(
        Lrclib("JewelcaseMobile/test ( https://example.invalid )", "http://127.0.0.1:${server.address.port}"),
        store,
        enabled = { enabled },
        clock = { now }
    )

    @After
    fun stop() = server.stop(0)

    private fun ask(title: String = "Wildflower", album: String? = "Indigo") = runBlocking {
        lyrics.lyrics("spotify:track:$title", title, "RM", album, 273_500)
    }

    @Test
    fun syncedLyricsWithTitleArtistAlbumAndLength() {
        known["Wildflower|Indigo"] = """{"syncedLyrics":"[00:01.00]Hello","plainLyrics":"Hello","instrumental":false}"""
        val result = ask()
        assertTrue(result.toString(), result is LyricsResult.Lyrics && result.lyrics.synced)
        assertEquals(
            mapOf("track_name" to "Wildflower", "artist_name" to "RM", "duration" to "274", "album_name" to "Indigo"),
            asked.single()
        )
        assertEquals("JewelcaseMobile/test ( https://example.invalid )", userAgent)
        // Kept: not asked again.
        ask()
        assertEquals(1, asked.size)
    }

    @Test
    fun againWithoutTheAlbumThenAMissKeptForThirtyDays() {
        known["Wildflower|"] = """{"syncedLyrics":null,"plainLyrics":"Hello","instrumental":false}"""
        val found = ask()
        assertTrue(found is LyricsResult.Lyrics && !found.lyrics.synced)
        assertEquals(listOf("Indigo", null), asked.map { it["album_name"] })

        asked.clear()
        assertEquals(LyricsResult.NoLyrics, ask("Unknown"))
        assertEquals(2, asked.size)
        now += SpotifyLyrics.MISS_AGAIN_MS - 1
        assertEquals(LyricsResult.NoLyrics, ask("Unknown"))
        assertEquals(2, asked.size)
        now += 2
        ask("Unknown")
        assertEquals(4, asked.size)
    }

    /** A Wi-Fi's login page, say: as good as offline. */
    @Test
    fun anAnswerThatIsntJsonIsNoAnswer() {
        known["Wildflower|Indigo"] = "<html>Please log in</html>"
        assertNull(ask())
        known["Wildflower|Indigo"] = """{"syncedLyrics":null,"plainLyrics":"Hello","instrumental":false}"""
        assertNull("not asked again at once", ask())
        now += SpotifyLyrics.OFFLINE_PAUSE_MS + 1
        assertTrue(ask() is LyricsResult.Lyrics)
    }

    @Test
    fun busyWaitsAnHourOrRetryAfter() {
        busy = 429 to "7200"
        assertNull(ask())
        busy = null
        now += SpotifyLyrics.BUSY_PAUSE_MS + 1
        // Retry-After said two hours.
        assertNull(ask())
        assertEquals(1, asked.size)
        now += 3600_000
        assertEquals(LyricsResult.NoLyrics, ask())

        // A 5xx without Retry-After: an hour.
        busy = 503 to null
        asked.clear()
        assertNull(ask("Other"))
        busy = null
        now += SpotifyLyrics.BUSY_PAUSE_MS - 1
        assertNull(ask("Other"))
        assertEquals(1, asked.size)
    }

    private fun record(synced: String, duration: Double = 273.5) =
        JSONObject().put("syncedLyrics", synced).put("plainLyrics", "x").put("duration", duration)
            .put("instrumental", false)

    private fun lyricsJson(synced: String) =
        JSONObject().put("syncedLyrics", synced).put("instrumental", false).toString()

    private val korean = "[00:01.00]밤하늘의 별\n[00:04.00]작은 노래\n[00:08.00]다시 만나요"

    @Test
    fun nonLatinLyricsGetARomanizationFromAnotherVersionOnce() {
        known["Wildflower|Indigo"] = lyricsJson(korean)
        versions = JSONArray()
            .put(record(korean))
            .put(record("[00:01.20]bamhaneurui byeol\n[00:04.20]jageun norae\n[00:08.20]dasi mannayo"))
            .toString()
        val result = ask()
        assertTrue(result.toString(), result is LyricsResult.Lyrics && result.lyrics.dual)
        val lines = (result as LyricsResult.Lyrics).lyrics.lines
        assertEquals("jageun norae", lines[1].secondary)
        assertEquals(mapOf("track_name" to "Wildflower", "artist_name" to "RM"), searched.single())
        // Kept with the lyrics: neither asked again.
        assertEquals(result, ask())
        assertEquals(1, asked.size)
        assertEquals(1, searched.size)
    }

    @Test
    fun noSearchForLatinLyricsAndNoFittingVersionIsKept() {
        known["Wildflower|Indigo"] = lyricsJson("[00:01.00]Hello")
        ask()
        assertEquals(0, searched.size)

        known["Other|Indigo"] = lyricsJson(korean)
        versions = JSONArray().put(record("[00:01.00]another song entirely")).toString()
        val result = ask("Other")
        assertTrue(result is LyricsResult.Lyrics && !result.lyrics.dual)
        ask("Other")
        assertEquals(1, searched.size)
        now += SpotifyLyrics.MISS_AGAIN_MS
        ask("Other")
        assertEquals(2, searched.size)
    }

    @Test
    fun aBusySearchStillShowsTheLyrics() {
        known["Wildflower|Indigo"] = lyricsJson(korean)
        searchBusy = true
        val result = ask()
        assertTrue(result is LyricsResult.Lyrics && !result.lyrics.dual)
        // Paused: the search isn't repeated at once, the lyrics still show.
        assertTrue(ask() is LyricsResult.Lyrics)
        assertEquals(1, searched.size)
        searchBusy = false
        now += SpotifyLyrics.BUSY_PAUSE_MS + 1
        ask()
        assertEquals(2, searched.size)
    }

    @Test
    fun instrumentalAndTurnedOff() {
        known["Inst|Indigo"] = """{"syncedLyrics":null,"plainLyrics":null,"instrumental":true}"""
        assertEquals(LyricsResult.Instrumental, ask("Inst"))
        enabled = false
        assertNull(ask("Wildflower"))
        assertEquals(1, asked.size)
    }

    @Test
    fun anAnswerIsKeptAlsoWhenTheSongWasSkippedMeanwhile() = runBlocking {
        known["Wildflower|Indigo"] = lyricsJson("[00:01.00]A line")
        // The song is skipped while LRCLIB answers.
        val reached = CompletableDeferred<Unit>()
        val answer = CountDownLatch(1)
        beforeAnswer = {
            reached.complete(Unit)
            answer.await(10, TimeUnit.SECONDS)
        }
        val asking = launch(Dispatchers.IO) { lyrics.lyrics("spotify:track:1", "Wildflower", "RM", "Indigo", 273_000) }
        reached.await()
        asking.cancel()
        answer.countDown()
        asking.join()
        assertEquals(true, stored["spotify:track:1"]?.found)
    }
}
