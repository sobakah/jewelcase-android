package io.github.sobakah.jewelcase.mobile.library

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONObject

/** Deezer's public API, for artists' pictures (no login). Blocking. */
interface DeezerSource {
    /** `GET /search/artist?q=<name>&limit=10`. */
    fun searchArtists(name: String): JSONObject

    /** `GET /artist/<id>/albums?limit=100`. */
    fun artistAlbums(id: Long): JSONObject
}

class Deezer(private val userAgent: String, @Volatile var base: String = BASE) : DeezerSource {
    /** Deezer refused (an `error` object, e.g. "Quota limit exceeded", or a 429 or 5xx). */
    class Refused(what: String) : IOException("Deezer: $what")

    override fun searchArtists(name: String) = request("/search/artist?q=${URLEncoder.encode(name, "UTF-8")}&limit=10")

    override fun artistAlbums(id: Long) = request("/artist/$id/albums?limit=100")

    private fun request(pathAndQuery: String): JSONObject {
        val connection = URL("$base$pathAndQuery").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "application/json")
            when (val status = connection.responseCode) {
                200 -> {}
                429, in 500..599 -> throw Refused("answered $status")
                else -> throw IOException("Deezer answered $status")
            }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            // Deezer answers errors with HTTP 200 and an `error` object (Jewelcase's `deezer_error`).
            json.optJSONObject("error")?.let { throw Refused(it.optString("message", it.toString())) }
            return json
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val BASE = "https://api.deezer.com"
        private const val TIMEOUT_MS = 20_000
    }
}

/**
 * Jewelcase's choice of an artist's Deezer picture (`metadata/src/lib.rs` at 8544d30:
 * `deezer_artists_named`, `parse_deezer_artists`, `album_overlap`, `pick_deezer`, `album_key`),
 * in Kotlin: an artist of exactly this name; of several, the one sharing the library's albums,
 * else one far better known than the others, else none (a wrong face is worse than none).
 */
object DeezerPick {
    /** How many artists of the same name are compared by their albums (`DEEZER_COMPARED`). */
    const val COMPARED = 3

    data class Artist(val id: Long, val fans: Long, val picture: String)

    /**
     * The artists of exactly this name in a Deezer artist search (ignoring case and spaces around
     * it), in Deezer's order; [Artist.picture] is empty for those without one.
     */
    fun artistsNamed(json: JSONObject, name: String): List<Artist> {
        val wanted = name.trim().lowercase(Locale.ROOT)
        val data = json.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { data.optJSONObject(it) }
            .filter { it.text("name")?.trim()?.lowercase(Locale.ROOT) == wanted }
            .mapNotNull { artist ->
                val id = artist.opt("id") as? Number ?: return@mapNotNull null
                val picture = (artist.text("picture_xl") ?: artist.text("picture_big"))
                    // Artists without a picture have an empty image ID here.
                    ?.takeUnless { "/images/artist//" in it }
                    .orEmpty()
                Artist(id.toLong(), (artist.opt("nb_fan") as? Number)?.toLong() ?: 0, picture)
            }
    }

    /** The artists of exactly this name that have a picture, in Deezer's order. */
    fun withPictures(json: JSONObject, name: String) = artistsNamed(json, name).filter { it.picture.isNotEmpty() }

    /** How many of the library's albums ([wanted], see [albumKey]) a Deezer album list has. */
    fun albumOverlap(json: JSONObject, wanted: List<String>): Int {
        val data = json.optJSONArray("data") ?: return 0
        val titles = (0 until data.length()).mapNotNull { data.optJSONObject(it)?.text("title") }
            .map(::albumKey).toSet()
        return wanted.count { it in titles }
    }

    /** The artist to use, from (shared albums, artist) pairs. */
    fun pick(ranked: List<Pair<Int, Artist>>): Artist? {
        ranked.singleOrNull()?.let { return it.second }
        val best = ranked.maxWithOrNull(compareBy({ it.first }, { it.second.fans })) ?: return null
        if (best.first > 0) return best.second
        val fans = ranked.map { it.second.fans }.sortedDescending()
        return best.second.takeIf { fans.size > 1 && fans[0] >= 10 * maxOf(fans[1], 1) }
    }

    /** An album title for comparing: lowercase, without "(Deluxe)"-style additions and punctuation. */
    fun albumKey(title: String): String {
        var depth = 0
        val key = StringBuilder()
        var i = 0
        while (i < title.length) {
            val c = title.codePointAt(i)
            i += Character.charCount(c)
            when {
                c == '('.code || c == '['.code -> depth++
                c == ')'.code || c == ']'.code -> depth = maxOf(depth - 1, 0)
                depth == 0 && isAlphanumeric(c) -> key.append(String(Character.toChars(c)).lowercase(Locale.ROOT))
            }
        }
        return key.toString()
    }

    /** Rust's `char::is_alphanumeric`: alphabetic or numeric. */
    private fun isAlphanumeric(c: Int) = Character.isAlphabetic(c) ||
        Character.getType(c).toByte().let {
            it == Character.DECIMAL_DIGIT_NUMBER || it == Character.LETTER_NUMBER || it == Character.OTHER_NUMBER
        }

    private fun JSONObject.text(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}
