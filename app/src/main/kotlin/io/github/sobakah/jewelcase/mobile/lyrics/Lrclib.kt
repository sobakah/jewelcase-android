package io.github.sobakah.jewelcase.mobile.lyrics

import io.github.sobakah.jewelcase.mobile.core.LyricsResult
import io.github.sobakah.jewelcase.mobile.core.onlineLyrics
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
        val connection = URL("$base/api/get?$query").openConnection() as HttpURLConnection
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
            return parse(JSONObject(connection.inputStream.bufferedReader().use { it.readText() }))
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
        cached(uri)?.let { return it }
        return asking.withLock {
            // The request before may have been for this song.
            cached(uri)?.let { return@withLock it }
            if (clock() < pausedUntil) return@withLock null
            val seconds = (durationMs + 999) / 1000
            val answer = try {
                withContext(Dispatchers.IO) {
                    lrclib.get(title, artist, album, seconds)
                        ?: album?.let { lrclib.get(title, artist, null, seconds) }
                }
            } catch (e: Lrclib.Busy) {
                log("LRCLIB asks to wait; not asking for a while")
                pausedUntil = clock() + maxOf(e.waitSeconds * 1000, BUSY_PAUSE_MS)
                return@withLock null
            } catch (e: IOException) {
                log("cannot ask LRCLIB: ${e.message}")
                pausedUntil = clock() + OFFLINE_PAUSE_MS
                return@withLock null
            }
            val row = OnlineLyricsEntity(
                uri = uri,
                checked = clock(),
                found = answer != null,
                synced = answer?.synced,
                plain = answer?.plain,
                instrumental = answer?.instrumental == true
            )
            store.put(row)
            result(row)
        }
    }

    /** The kept answer while it holds ("not found" for 30 days). */
    private suspend fun cached(uri: String): LyricsResult? {
        val row = store.get(uri) ?: return null
        return when {
            row.found -> result(row)
            clock() - row.checked < MISS_AGAIN_MS -> LyricsResult.NoLyrics
            else -> null
        }
    }

    private fun result(row: OnlineLyricsEntity): LyricsResult =
        if (row.found) onlineLyrics(row.synced, row.plain, row.instrumental) else LyricsResult.NoLyrics

    companion object {
        const val MISS_AGAIN_MS = 30L * 24 * 3600 * 1000
        const val BUSY_PAUSE_MS = 3600_000L
        const val OFFLINE_PAUSE_MS = 600_000L
    }
}
