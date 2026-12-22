package io.github.sobakah.jewelcase.mobile.matching

import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.library.db.MbIsrcEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/**
 * MusicBrainz, for the ISRCs of a release's songs (DESIGN.md §5.4; Jewelcase's
 * `metadata::Client::release_isrcs`). At most one request a second, as MusicBrainz asks, and a
 * User-Agent naming the app and its source; nothing about the user is sent. A 503 (busy, or
 * too fast) is tried twice more, waiting longer each time. Blocking.
 */
class MusicBrainz(
    private val userAgent: String,
    @Volatile var base: String = "https://musicbrainz.org",
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep
) {
    class NotFound(release: String) : IOException("MusicBrainz doesn't know $release")

    class Busy : WordedException(R.string.error_busy, "MusicBrainz", message = "MusicBrainz is busy")

    private var last = 0L

    /** (disc, number, ISRC) for the songs of [release] that have one. */
    fun releaseIsrcs(release: String): List<Triple<Int, Int, String>> {
        require(MBID.matches(release)) { "not a MusicBrainz ID: $release" }
        return parseReleaseIsrcs(json("release/$release", "inc=recordings+isrcs") ?: throw NotFound(release))
    }

    /**
     * Any of MusicBrainz's JSON answers ([path] below `/ws/2/`, [query] without `fmt`): the
     * ISRCs, and an artist's links (`ArtistAboutLookup`). `null`: not there (404, 400). At most
     * one request a second, across both.
     */
    @Synchronized
    fun json(path: String, query: String): JSONObject? {
        var attempt = 0
        while (true) {
            val wait = last + INTERVAL_MS - clock()
            if (wait > 0) sleep(wait)
            val connection = URL("$base/ws/2/$path?$query&fmt=json").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 20_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("User-Agent", userAgent)
                connection.setRequestProperty("Accept", "application/json")
                val status = connection.responseCode
                last = clock()
                when (status) {
                    200 -> {
                        val text = connection.inputStream.bufferedReader().use { it.readText() }
                        return try {
                            JSONObject(text)
                        } catch (e: JSONException) {
                            // A login page of a Wi-Fi, say.
                            throw IOException("MusicBrainz's answer can't be read", e)
                        }
                    }

                    404, 400 -> return null

                    503 -> if (attempt < 2) {
                        attempt++
                        sleep(INTERVAL_MS * 2 * attempt)
                    } else {
                        throw Busy()
                    }

                    else -> throw WordedException(
                        R.string.error_answered,
                        "MusicBrainz",
                        "HTTP $status",
                        message = "MusicBrainz answered $status"
                    )
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    companion object {
        const val INTERVAL_MS = 1000L
        val MBID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

        /**
         * Jewelcase's `parse_release_isrcs`: every ISRC of each recording, by disc and position (a
         * recording often has several, and Spotify's copy may carry any).
         */
        fun parseReleaseIsrcs(release: JSONObject): List<Triple<Int, Int, String>> {
            val isrcs = mutableListOf<Triple<Int, Int, String>>()
            val media = release.optJSONArray("media") ?: return isrcs
            for (m in 0 until media.length()) {
                val medium = media.optJSONObject(m) ?: continue
                val disc = medium.optInt("position", -1).takeIf { it >= 0 } ?: continue
                val tracks = medium.optJSONArray("tracks") ?: continue
                for (t in 0 until tracks.length()) {
                    val track = tracks.optJSONObject(t) ?: continue
                    val position = track.optInt("position", -1).takeIf { it >= 0 } ?: continue
                    val list = track.optJSONObject("recording")?.optJSONArray("isrcs") ?: continue
                    for (i in 0 until list.length()) {
                        val isrc = list.optString(i).trim().uppercase().takeIf { it.length == 12 } ?: continue
                        val entry = Triple(disc, position, isrc)
                        if (entry !in isrcs) isrcs += entry
                    }
                }
            }
            return isrcs
        }
    }
}

/** What the ISRC lookup reads and keeps (Room in the app). */
interface IsrcStore {
    suspend fun releasesToLookUp(since: Long): List<String>

    suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>)
}

class RoomIsrcStore(private val dao: SpotifyDao) : IsrcStore {
    override suspend fun releasesToLookUp(since: Long) = dao.releasesToLookUp(since)

    override suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>) =
        dao.saveRelease(release, isrcs)
}

/**
 * Finds ISRCs for library songs that carry none (DESIGN.md §5.4): one request per release
 * (the files' `MUSICBRAINZ_ALBUMID`), each release once, again after half a year. A busy
 * MusicBrainz or a lost network stops the round; the rest waits for the next one.
 */
class IsrcLookup(
    private val store: IsrcStore,
    private val musicBrainz: MusicBrainz,
    private val clock: () -> Long = System::currentTimeMillis
) {
    data class Result(val releases: Int, val isrcs: Int, val stopped: String?)

    suspend fun run(): Result = withContext(Dispatchers.IO) {
        val releases = store.releasesToLookUp(clock() - HALF_YEAR_MS)
            .filter { MusicBrainz.MBID.matches(it) }
        var looked = 0
        var found = 0
        for (release in releases) {
            try {
                val isrcs = musicBrainz.releaseIsrcs(release)
                store.saveRelease(
                    MbReleaseEntity(release, clock(), ok = true),
                    isrcs.map { (disc, number, isrc) -> MbIsrcEntity(release, disc, number, isrc) }
                )
                found += isrcs.size
            } catch (_: MusicBrainz.NotFound) {
                store.saveRelease(MbReleaseEntity(release, clock(), ok = false), emptyList())
            } catch (e: IOException) {
                return@withContext Result(looked, found, e.message ?: e.javaClass.simpleName)
            }
            looked++
        }
        Result(looked, found, null)
    }

    companion object {
        const val HALF_YEAR_MS = 182L * 24 * 3600 * 1000
    }
}
