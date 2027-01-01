package io.github.sobakah.jewelcase.mobile.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyApi
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyShelves
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A song as its menu's *Go to Album*, *Go to Artist*, *Details* and *Copy Title* see it: its
 * library file if it has one (a library song, or a Spotify song played from its file), its
 * Spotify URI, its first artist, and the Spotify album or artist when the page knows them.
 */
data class SongRef(
    val title: String,
    val trackId: Long? = null,
    val spotifyUri: String? = null,
    val artist: String? = null,
    val spotifyAlbumId: String? = null,
    val spotifyArtistId: String? = null,
    /** For a Spotify song's Details when the app has nothing kept of it (the player's song). */
    val album: String? = null,
    val durationMs: Long? = null
)

/** A [SongRef] kept across the activity's restarts (Details stays open when the phone turns). */
val SongRefSaver: Saver<SongRef?, Any> = listSaver(
    save = { song ->
        if (song == null) {
            emptyList()
        } else {
            listOf(
                song.title,
                song.trackId,
                song.spotifyUri,
                song.artist,
                song.spotifyAlbumId,
                song.spotifyArtistId,
                song.album,
                song.durationMs
            )
        }
    },
    restore = { saved ->
        if (saved.isEmpty()) {
            null
        } else {
            SongRef(
                saved[0] as String,
                saved[1] as Long?,
                saved[2] as String?,
                saved[3] as String?,
                saved[4] as String?,
                saved[5] as String?,
                saved[6] as String?,
                saved[7] as Long?
            )
        }
    }
)

/** The library's part of [SongLinks] ([io.github.sobakah.jewelcase.mobile.library.db.LibraryDao]). */
interface LibraryLinks {
    suspend fun albumKeyOf(trackId: Long): String?

    suspend fun creditedArtistKey(albumKey: String): String?

    suspend fun artistKeyNamed(name: String): String?

    /** The artists of a song whose file lists them one by one. */
    suspend fun listedArtists(trackId: Long): List<String>
}

/**
 * Where *Go to Album* and *Go to Artist* lead (Jewelcase's player links): the library's page
 * when the library has the album or the artist, else Spotify's. A Spotify song's album and
 * artists are asked of Spotify when chosen (`GET /tracks/{id}`, one request, kept for good:
 * they don't change), and the album once more for its barcode (its songs, kept 90 days), as on
 * the desktop.
 */
class SongLinks(private val library: LibraryLinks, private val shelves: SpotifyShelves, private val api: SpotifyApi) {
    /** A song's Spotify album ID and its artists (ID, name). */
    private data class Links(val albumId: String?, val artists: List<Pair<String, String>>)

    private val asked = mutableMapOf<String, Links>()

    fun hasAlbum(song: SongRef) = song.trackId != null || song.spotifyAlbumId != null || spotifyId(song) != null

    fun hasArtist(song: SongRef) = hasAlbum(song) || song.artist != null || song.spotifyArtistId != null

    /** The album's page; `null` when there's none to open. Throws as [SpotifyApi]. */
    suspend fun album(song: SongRef): PageKey? {
        song.trackId?.let { id -> return library.albumKeyOf(id)?.let(PageKey::AlbumPage) }
        val albumId = song.spotifyAlbumId ?: links(song)?.albumId ?: return null
        return shelves.libraryAlbumKey(albumId)?.let(PageKey::AlbumPage) ?: PageKey.SpotifyAlbumPage(albumId)
    }

    /**
     * The artist's page: the library's artist of the song's artist's name, else for a library song
     * the first its file lists that the library has, else its album's artist; else Spotify's artist, known or asked. Throws as [SpotifyApi].
     */
    suspend fun artist(song: SongRef): PageKey? {
        song.artist?.let { library.artistKeyNamed(it) }?.let { return PageKey.ArtistPage(it) }
        song.trackId?.let { id ->
            for (name in library.listedArtists(id)) {
                library.artistKeyNamed(name)?.let { return PageKey.ArtistPage(it) }
            }
            val key = library.albumKeyOf(id)?.let { library.creditedArtistKey(it) }
            if (key != null) return PageKey.ArtistPage(key)
        }
        song.spotifyArtistId?.let { return PageKey.SpotifyArtistPage(it) }
        song.artist?.let { shelves.knownArtistNamed(it) }?.let { return PageKey.SpotifyArtistPage(it) }
        val (id, name) = links(song)?.artists?.firstOrNull() ?: return null
        library.artistKeyNamed(name)?.let { return PageKey.ArtistPage(it) }
        return PageKey.SpotifyArtistPage(id)
    }

    /**
     * The page of an artist met in plays (the listening statistics): the library's of that name,
     * else the Spotify artist of that name on one of [songs] (Spotify URIs of songs credited to
     * them), so that a namesake isn't taken for them; else a known one of the name. Throws as
     * [SpotifyApi].
     */
    suspend fun artistNamed(name: String, songs: List<String>): PageKey? {
        library.artistKeyNamed(name)?.let { return PageKey.ArtistPage(it) }
        for (uri in songs.distinct().take(MAX_SONGS_ASKED)) {
            val artist = links(SongRef(name, spotifyUri = uri))?.artists
                ?.firstOrNull { (_, credited) -> credited.trim().equals(name.trim(), ignoreCase = true) }
            if (artist != null) return PageKey.SpotifyArtistPage(artist.first)
        }
        return shelves.knownArtistNamed(name)?.let(PageKey::SpotifyArtistPage)
    }

    private suspend fun links(song: SongRef): Links? {
        val id = spotifyId(song) ?: return null
        synchronized(asked) { asked[id] }?.let { return it }
        val links = shelves.keptLinks(id)?.let { (albumId, artists) -> Links(albumId, artists) }
            ?: withContext(Dispatchers.IO) { api.trackLinks(id) }.let { asked ->
                Links(asked.album?.id, asked.artists).also { shelves.keepLinks(id, it.albumId, it.artists) }
            }
        synchronized(asked) { asked[id] = links }
        return links
    }

    /** Settings cleared what's kept. */
    fun forgetKept() = synchronized(asked) { asked.clear() }

    private companion object {
        /** Songs asked about for [artistNamed]: the first usually has them. */
        const val MAX_SONGS_ASKED = 3
    }

    private fun spotifyId(song: SongRef) =
        song.spotifyUri?.takeIf { it.startsWith("spotify:track:") }?.removePrefix("spotify:track:")?.ifEmpty { null }
}
