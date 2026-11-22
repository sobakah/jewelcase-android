package io.github.sobakah.jewelcase.mobile.lyrics

import com.sun.net.httpserver.HttpServer
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import java.net.InetSocketAddress
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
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
    private var busy: Pair<Int, String?>? = null

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/get") { exchange ->
            val query = exchange.requestURI.rawQuery.split('&').associate {
                val (k, v) = it.split('=', limit = 2)
                k to URLDecoder.decode(v, "UTF-8")
            }
            asked += query
            userAgent = exchange.requestHeaders.getFirst("User-Agent")
            val interrupt = busy
            val body = known["${query["track_name"]}|${query["album_name"].orEmpty()}"]
            val status = interrupt?.first ?: if (body != null) 200 else 404
            interrupt?.second?.let { exchange.responseHeaders.add("Retry-After", it) }
            val bytes = (body ?: """{"code":404,"name":"TrackNotFound"}""").toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    private val stored = mutableMapOf<String, OnlineLyricsEntity>()
    private val store = object : OnlineLyricsStore {
        override suspend fun get(uri: String) = stored[uri]

        override suspend fun put(lyrics: OnlineLyricsEntity) {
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

    @Test
    fun instrumentalAndTurnedOff() {
        known["Inst|Indigo"] = """{"syncedLyrics":null,"plainLyrics":null,"instrumental":true}"""
        assertEquals(LyricsResult.Instrumental, ask("Inst"))
        enabled = false
        assertNull(ask("Wildflower"))
        assertEquals(1, asked.size)
    }
}
