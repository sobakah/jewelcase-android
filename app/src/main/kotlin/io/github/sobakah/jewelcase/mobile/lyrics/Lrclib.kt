package io.github.sobakah.jewelcase.mobile.lyrics

import io.github.sobakah.jewelcase.mobile.core.LrclibRecord
import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.core.onlineLyricsRomanized
import io.github.sobakah.jewelcase.mobile.core.onlineNeedsRomanization
import io.github.sobakah.jewelcase.mobile.core.pickRomanization
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * LRCLIB's `GET /api/get` (Jewelcase's `metadata::Client::lrclib`): a song's lyrics by title,
 * artist, album and length. Blocking.
 */
class Lrclib(private val userAgent: String, @Volatile var base: String = BASE) {
    data class Answer(val synced: String?, val plain: String?, val instrumental: Boolean)

    /** LRCLIB asks to wait (429) or fails (5xx); [waitSeconds] from `Retry-After`, 0 if none. */
    class Busy(val waitSeconds: Long) : IOException("LRCLIB is busy")

    /** The lyrics, or `null` when LRCLIB has none (404). */
    fun get(title: String, artist: String, album: String?, durationSeconds: Long): Answer? {
        val query = buildString {
            append("track_name=").append(encode(title))
            append("&artist_name=").append(encode(artist))
            append("&duration=").append(durationSeconds)
            album?.takeIf { it.isNotEmpty() }?.let { append("&album_name=").append(encode(it)) }
        }
        return request("/api/get?$query")?.let { parse(JSONObject(it)) }
    }

    /**
     * Every version LRCLIB holds of a song (`/api/search`, at most 20): other uploads, some of
     * them romanized or two-line.
     */
    fun search(title: String, artist: String): List<LrclibRecord> {
        val text =
            request("/api/search?track_name=${encode(title)}&artist_name=${encode(artist)}") ?: return emptyList()
        val records = JSONArray(text)
        return (0 until records.length()).mapNotNull { records.optJSONObject(it) }.map {
            val answer = parse(it)
            LrclibRecord(answer.synced, answer.plain, it.optDouble("duration", 0.0), answer.instrumental)
        }
    }

    /** The answer's text, or `null` for a 404. */
    private fun request(pathAndQuery: String): String? {
        val connection = URL("$base$pathAndQuery").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "application/json")
            when (val status = connection.responseCode) {
                404 -> return null
                429, in 500..599 -> throw Busy(connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 0)
                200 -> {}
                else -> throw IOException("LRCLIB answered $status")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val BASE = "https://lrclib.net"
        private const val TIMEOUT_MS = 20_000

        /** Jewelcase's `parse_lrclib`. */
        fun parse(json: JSONObject) = Answer(
            synced = json.optString("syncedLyrics").takeIf { !json.isNull("syncedLyrics") && it.isNotEmpty() },
            plain = json.optString("plainLyrics").takeIf { !json.isNull("plainLyrics") && it.isNotEmpty() },
            instrumental = json.optBoolean("instrumental")
        )

        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    }
}

/** Where LRCLIB's answers are kept (Room in the app). */
interface OnlineLyricsStore {
    suspend fun get(uri: String): OnlineLyricsEntity?

    suspend fun put(lyrics: OnlineLyricsEntity)
}

class RoomOnlineLyricsStore(private val dao: SpotifyDao) : OnlineLyricsStore {
    override suspend fun get(uri: String) = dao.onlineLyrics(uri)

    override suspend fun put(lyrics: OnlineLyricsEntity) = dao.saveOnlineLyrics(lyrics)
}

/**
 * Lyrics for Spotify songs from LRCLIB (DESIGN.md §8), as gently as Jewelcase asks
 * (`app/src/lrclib.rs`):
 * - only for the song that plays, and only while its lyrics are on screen (the caller's part);
 * - every answer is kept, "not found" too (asked again after 30 days);
 * - after a 429 or a 5xx nothing is asked for an hour at least (`Retry-After` if longer);
 *   after a network error for 10 minutes;
 * - one request at a time, a second one without the album if the first found nothing (Spotify's
 *   album names often differ: "(2011 Remaster)").
 *
 * Lyrics in a non-Latin script without a romanization get one more request, once (DESIGN.md
 * §8): LRCLIB's other versions of the song (`/api/search`), from which Rust picks a two-line or
 * romanized one that fits (`pick_romanization`); there's no lyrembed on the phone.
 */
class SpotifyLyrics(
    private val lrclib: Lrclib,
    private val store: OnlineLyricsStore,
    /** *Online* and *Lyrics From LRCLIB* are on. */
    private val enabled: suspend () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {}
) {
    private val asking = Mutex()

    @Volatile
    private var pausedUntil = 0L

    /** The lyrics, [LyricsResult.NoLyrics] when LRCLIB has none; `null` when it wasn't asked. */
    suspend fun lyrics(uri: String, title: String, artist: String, album: String?, durationMs: Long): LyricsResult? {
        if (!enabled()) return null
        store.get(uri)?.let { row -> if (holds(row) && !romanizationDue(row)) return result(row) }
        return asking.withLock {
            // The request before may have been for this song.
            var row = store.get(uri)?.takeIf(::holds)
            if (row == null) {
                if (clock() < pausedUntil) return@withLock null
                row = withContext(NonCancellable) { ask(uri, title, artist, album, durationMs) } ?: return@withLock null
            }
            if (romanizationDue(row) && clock() >= pausedUntil) row = romanize(row, title, artist, durationMs)
            result(row)
        }
    }

    /**
     * Asks LRCLIB and keeps the answer; also when the song has changed meanwhile, or skipping
     * through songs would ask for the same ones again and again.
     */
    private suspend fun ask(
        uri: String,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): OnlineLyricsEntity? {
        val seconds = (durationMs + 999) / 1000
        val answer = asked {
            lrclib.get(title, artist, album, seconds) ?: album?.let { lrclib.get(title, artist, null, seconds) }
        } ?: return null
        return OnlineLyricsEntity(
            uri = uri,
            checked = clock(),
            found = answer.value != null,
            synced = answer.value?.synced,
            plain = answer.value?.plain,
            instrumental = answer.value?.instrumental == true
        ).also { store.put(it) }
    }

    /** A kept answer holds: lyrics for good, "not found" for 30 days. */
    private fun holds(row: OnlineLyricsEntity) = row.found || clock() - row.checked < MISS_AGAIN_MS

    /** Non-Latin lyrics without a romanization, not looked for yet (or nothing found 30 days ago). */
    private fun romanizationDue(row: OnlineLyricsEntity): Boolean {
        if (!row.found || !onlineNeedsRomanization(row.synced, row.plain, row.instrumental)) return false
        val checked = row.romanizationChecked ?: return true
        return row.romanized == null && clock() - checked >= MISS_AGAIN_MS
    }

    private suspend fun romanize(
        row: OnlineLyricsEntity,
        title: String,
        artist: String,
        durationMs: Long
    ): OnlineLyricsEntity {
        // LRCLIB asks for a pause between requests in a row.
        delay(BETWEEN_REQUESTS_MS)
        return withContext(NonCancellable) { searchRomanization(row, title, artist, durationMs) }
    }

    private suspend fun searchRomanization(
        row: OnlineLyricsEntity,
        title: String,
        artist: String,
        durationMs: Long
    ): OnlineLyricsEntity {
        val records = asked { lrclib.search(title, artist) }?.value ?: return row
        val picked = pickRomanization(row.synced, row.plain, row.instrumental, durationMs / 1000.0, records)
        log(
            if (picked !=
                null
            ) {
                "a romanization from LRCLIB's other versions"
            } else {
                "no romanization among ${records.size} versions"
            }
        )
        return row.copy(romanized = picked, romanizationChecked = clock()).also { store.put(it) }
    }

    /** A request's answer in a box (it may be `null`); `null` when LRCLIB couldn't be asked. */
    private suspend fun <T> asked(request: () -> T): Asked<T>? = try {
        Asked(withContext(Dispatchers.IO) { request() })
    } catch (e: Lrclib.Busy) {
        log("LRCLIB asks to wait; not asking for a while")
        pausedUntil = clock() + maxOf(e.waitSeconds * 1000, BUSY_PAUSE_MS)
        null
    } catch (e: IOException) {
        notAsked(e)
    } catch (e: JSONException) {
        // A login page of a Wi-Fi, say, instead of LRCLIB's answer.
        notAsked(e)
    }

    private fun notAsked(e: Exception): Nothing? {
        log("cannot ask LRCLIB: ${e.message}")
        pausedUntil = clock() + OFFLINE_PAUSE_MS
        return null
    }

    private class Asked<T>(val value: T)

    private fun result(row: OnlineLyricsEntity): LyricsResult = if (row.found) {
        onlineLyricsRomanized(row.synced, row.plain, row.instrumental, row.romanized)
    } else {
        LyricsResult.NoLyrics
    }

    companion object {
        const val MISS_AGAIN_MS = 30L * 24 * 3600 * 1000
        const val BUSY_PAUSE_MS = 3600_000L
        const val OFFLINE_PAUSE_MS = 600_000L
        const val BETWEEN_REQUESTS_MS = 300L
    }
}
