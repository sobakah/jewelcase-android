package io.github.sobakah.jewelcase.mobile.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * A device's sync file (docs/SYNC.md, version 1): what it knows of the user's choices, ISRCs,
 * lyrics, aliases, plays and local playlists. Times are Unix ms (`at`, `written`, `created`,
 * `modified`) or Unix seconds (`played`, `checked`), as the spec says.
 */
data class SyncFile(
    val device: String,
    val name: String,
    val written: Long,
    val choices: List<Choice> = emptyList(),
    val isrcs: List<Release> = emptyList(),
    val lyrics: List<Lyrics> = emptyList(),
    /** lyrembed's alias list (the desktop's); null: none given. */
    val aliases: String? = null,
    val plays: List<Play> = emptyList(),
    val playlists: List<Playlist> = emptyList()
) {
    /** A library song as another device finds it: its path below the music folder, else what identifies it. */
    data class SongFile(
        val path: String?,
        val isrc: String?,
        val title: String?,
        val artist: String?,
        val album: String?,
        val durationMs: Long?
    )

    /** The user's choice for a Spotify song: "file", "spotify", or null (forgotten). */
    data class Choice(val uri: String, val choice: String?, val file: SongFile?, val at: Long)

    /** MusicBrainz's ISRCs of a release: (disc, position, ISRC); `checked` in Unix seconds. */
    data class Release(val release: String, val checked: Long, val isrcs: List<Triple<Int, Int, String>>)

    data class Lyrics(
        val uri: String,
        val checked: Long,
        val found: Boolean,
        val synced: String?,
        val plain: String?,
        val instrumental: Boolean,
        val romanized: String?
    )

    data class Play(
        val id: String,
        val played: Long,
        val msPlayed: Long,
        val title: String,
        val artist: String?,
        val album: String?,
        val albumArtist: String?,
        val genre: String?,
        val uri: String?,
        val path: String?,
        /** The artists one by one, where the device knows them (Jewelcase from 1.6). */
        val artists: List<String> = emptyList()
    )

    data class PlaylistSong(
        val uri: String?,
        val path: String?,
        val isrc: String?,
        val title: String,
        val artists: List<String>,
        val album: String?,
        val durationMs: Long,
        val imageUrl: String?
    )

    data class Playlist(
        val id: String,
        val name: String,
        val created: Long,
        val modified: Long,
        val deleted: Boolean,
        val songs: List<PlaylistSong>,
        /** The Spotify playlist it is linked with (published), if any. */
        val spotify: String? = null
    )

    companion object {
        const val FORMAT = "jewelcase-sync"
        const val VERSION = 1
        const val PREFIX = "jewelcase-sync-"
        const val SUFFIX = ".json"

        fun fileName(device: String) = "$PREFIX$device$SUFFIX"
    }
}

/** Sync files to and from JSON; a file that isn't one, or of a newer version, reads as null. */
object SyncJson {
    fun encode(file: SyncFile): String = JSONObject().apply {
        put("format", SyncFile.FORMAT)
        put("version", SyncFile.VERSION)
        put("device", file.device)
        put("name", file.name)
        put("written", file.written)
        put("choices", JSONArray(file.choices.map(::choice)))
        put("isrcs", JSONArray(file.isrcs.map(::release)))
        put("lyrics", JSONArray(file.lyrics.map(::lyrics)))
        file.aliases?.let { put("aliases", it) }
        put("plays", JSONArray(file.plays.map(::play)))
        put("playlists", JSONArray(file.playlists.map(::playlist)))
    }.toString()

    fun decode(text: String): SyncFile? {
        val json = try {
            JSONObject(text)
        } catch (_: org.json.JSONException) {
            return null
        }
        if (json.optString("format") != SyncFile.FORMAT) return null
        if (json.optInt("version", Int.MAX_VALUE) > SyncFile.VERSION) return null
        val device = json.optString("device").ifEmpty { return null }
        return SyncFile(
            device = device,
            name = json.optString("name"),
            written = json.optLong("written"),
            choices = json.objects("choices").mapNotNull(::choiceOf),
            isrcs = json.objects("isrcs").mapNotNull(::releaseOf),
            lyrics = json.objects("lyrics").mapNotNull(::lyricsOf),
            aliases = json.text("aliases"),
            plays = json.objects("plays").mapNotNull(::playOf),
            playlists = json.objects("playlists").mapNotNull(::playlistOf)
        )
    }

    private fun song(file: SyncFile.SongFile) = JSONObject().apply {
        putOpt("path", file.path)
        putOpt("isrc", file.isrc)
        putOpt("title", file.title)
        putOpt("artist", file.artist)
        putOpt("album", file.album)
        putOpt("durationMs", file.durationMs)
    }

    private fun songOf(json: JSONObject?) = json?.let {
        SyncFile.SongFile(
            it.text("path"),
            it.text("isrc"),
            it.text("title"),
            it.text("artist"),
            it.text("album"),
            it.longOrNull("durationMs")
        )
    }

    private fun choice(c: SyncFile.Choice) = JSONObject().apply {
        put("uri", c.uri)
        put("choice", c.choice ?: JSONObject.NULL)
        c.file?.let { put("file", song(it)) }
        put("at", c.at)
    }

    private fun choiceOf(json: JSONObject): SyncFile.Choice? {
        val uri = json.text("uri") ?: return null
        val choice = json.text("choice")?.takeIf { it == "file" || it == "spotify" }
        return SyncFile.Choice(uri, choice, songOf(json.optJSONObject("file")), json.optLong("at"))
    }

    private fun release(r: SyncFile.Release) = JSONObject().apply {
        put("release", r.release)
        put("checked", r.checked)
        put("isrcs", JSONArray(r.isrcs.map { (disc, position, isrc) -> JSONArray(listOf(disc, position, isrc)) }))
    }

    private fun releaseOf(json: JSONObject): SyncFile.Release? {
        val id = json.text("release") ?: return null
        val list = json.optJSONArray("isrcs") ?: JSONArray()
        val isrcs = (0 until list.length()).mapNotNull { i ->
            val entry = list.optJSONArray(i) ?: return@mapNotNull null
            val isrc = entry.optString(2).takeIf { it.length == ISRC_LENGTH } ?: return@mapNotNull null
            Triple(entry.optInt(0), entry.optInt(1), isrc.uppercase())
        }
        return SyncFile.Release(id, json.optLong("checked"), isrcs)
    }

    private fun lyrics(l: SyncFile.Lyrics) = JSONObject().apply {
        put("uri", l.uri)
        put("checked", l.checked)
        put("found", l.found)
        putOpt("synced", l.synced)
        putOpt("plain", l.plain)
        put("instrumental", l.instrumental)
        putOpt("romanized", l.romanized)
    }

    private fun lyricsOf(json: JSONObject): SyncFile.Lyrics? {
        val uri = json.text("uri") ?: return null
        return SyncFile.Lyrics(
            uri,
            json.optLong("checked"),
            json.optBoolean("found"),
            json.text("synced"),
            json.text("plain"),
            json.optBoolean("instrumental"),
            json.text("romanized")
        )
    }

    private fun play(p: SyncFile.Play) = JSONObject().apply {
        put("id", p.id)
        put("played", p.played)
        put("msPlayed", p.msPlayed)
        put("title", p.title)
        putOpt("artist", p.artist)
        if (p.artists.isNotEmpty()) put("artists", JSONArray(p.artists))
        putOpt("album", p.album)
        putOpt("albumArtist", p.albumArtist)
        putOpt("genre", p.genre)
        putOpt("uri", p.uri)
        putOpt("path", p.path)
    }

    private fun playOf(json: JSONObject): SyncFile.Play? {
        val id = json.text("id") ?: return null
        return SyncFile.Play(
            id,
            json.optLong("played"),
            json.optLong("msPlayed"),
            json.optString("title"),
            json.text("artist"),
            json.text("album"),
            json.text("albumArtist"),
            json.text("genre"),
            json.text("uri"),
            json.text("path"),
            json.names("artists")
        )
    }

    private fun playlist(p: SyncFile.Playlist) = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("created", p.created)
        put("modified", p.modified)
        put("deleted", p.deleted)
        putOpt("spotify", p.spotify)
        put(
            "songs",
            JSONArray(
                p.songs.map { s ->
                    JSONObject().apply {
                        putOpt("uri", s.uri)
                        putOpt("path", s.path)
                        putOpt("isrc", s.isrc)
                        put("title", s.title)
                        put("artists", JSONArray(s.artists))
                        putOpt("album", s.album)
                        put("durationMs", s.durationMs)
                        putOpt("imageUrl", s.imageUrl)
                    }
                }
            )
        )
    }

    private fun playlistOf(json: JSONObject): SyncFile.Playlist? {
        val id = json.text("id") ?: return null
        val songs = json.objects("songs").map { s ->
            SyncFile.PlaylistSong(
                s.text("uri"),
                s.text("path"),
                s.text("isrc"),
                s.optString("title"),
                s.names("artists"),
                s.text("album"),
                s.optLong("durationMs"),
                s.text("imageUrl")
            )
        }
        return SyncFile.Playlist(
            id,
            json.optString("name"),
            json.optLong("created"),
            json.optLong("modified"),
            json.optBoolean("deleted"),
            songs,
            json.text("spotify")
        )
    }

    private fun JSONObject.text(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun JSONObject.names(key: String): List<String> {
        val names = optJSONArray(key) ?: return emptyList()
        return (0 until names.length()).map { names.optString(it) }.filter { it.isNotEmpty() }
    }

    private fun JSONObject.longOrNull(key: String) = if (has(key) && !isNull(key)) optLong(key) else null

    private fun JSONObject.objects(key: String): List<JSONObject> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private const val ISRC_LENGTH = 12
}
