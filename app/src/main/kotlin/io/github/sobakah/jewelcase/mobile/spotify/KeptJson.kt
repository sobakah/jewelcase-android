package io.github.sobakah.jewelcase.mobile.spotify

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Spotify's answers as the database keeps them (version 20): an album's songs, a song's links.
 * `decode` gives `null` for what it can't read (another version's, damaged), which is then asked
 * for again.
 */
object KeptJson {
    fun encodeSongs(songs: List<SpotifyAlbumSong>): String = JSONArray().apply {
        songs.forEach { entry ->
            val song = entry.song
            put(
                JSONObject()
                    .put("uri", song.uri)
                    .put("title", song.title)
                    .put("artists", JSONArray(song.artists))
                    .put("album", song.album ?: JSONObject.NULL)
                    .put("durationMs", song.durationMs)
                    .put("isrc", song.isrc ?: JSONObject.NULL)
                    .put("imageUrl", song.imageUrl ?: JSONObject.NULL)
                    .put("isLocal", song.isLocal)
                    .put("isPlayable", song.isPlayable)
                    .put("disc", entry.disc)
                    .put("number", entry.number)
            )
        }
    }.toString()

    fun decodeSongs(json: String): List<SpotifyAlbumSong>? = try {
        val array = JSONArray(json)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val artists = o.getJSONArray("artists")
            SpotifyAlbumSong(
                SpotifySong(
                    uri = o.getString("uri"),
                    title = o.getString("title"),
                    artists = (0 until artists.length()).map(artists::getString),
                    album = o.text("album"),
                    durationMs = o.getLong("durationMs"),
                    isrc = o.text("isrc"),
                    imageUrl = o.text("imageUrl"),
                    isLocal = o.getBoolean("isLocal"),
                    isPlayable = o.getBoolean("isPlayable")
                ),
                disc = o.getInt("disc"),
                number = o.getInt("number")
            )
        }
    } catch (_: JSONException) {
        null
    }

    /** A song's artists: `[[id, name], …]`. */
    fun encodeArtists(artists: List<Pair<String, String>>): String =
        JSONArray().apply { artists.forEach { (id, name) -> put(JSONArray().put(id).put(name)) } }.toString()

    fun decodeArtists(json: String): List<Pair<String, String>>? = try {
        val array = JSONArray(json)
        (0 until array.length()).map { i -> array.getJSONArray(i).let { it.getString(0) to it.getString(1) } }
    } catch (_: JSONException) {
        null
    }

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name)
}
