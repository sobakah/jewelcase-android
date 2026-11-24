package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spotify's part of the Search tab (DESIGN.md §7.2), as Jewelcase asks (CONCEPT.md, *Spotify in
 * search*): one request for songs, albums and artists, each query once while the app runs, 10
 * of each (Development Mode's limit); each with the library's copy when there is one (a song
 * the matcher is sure of, the same release, an artist of that name). A failed search is no
 * answer: it is asked again next time.
 */
class SpotifySearch(
    private val api: SpotifyApi,
    private val matcher: Matcher,
    /** The library's album key of each album (the same release), or `null`. */
    private val libraryAlbums: suspend (List<SpotifyAlbum>) -> List<String?> = { albums -> albums.map { null } },
    /** The library's artist of this name, or `null`. */
    private val libraryArtist: suspend (String) -> String? = { null },
    /** Where the request counts go (Android's log; nowhere in the JVM tests). */
    private val log: (String) -> Unit = { android.util.Log.i("JcSpotify", it) }
) {
    /** A Spotify song, with the library song it surely is (it then plays from the file). */
    data class Result(val song: SpotifySong, val libraryTrackId: Long?)

    /** A Spotify album, with the library's album that is the same release. */
    data class AlbumResult(val album: SpotifyAlbum, val libraryAlbumKey: String?)

    /** A Spotify artist, with the library's artist of that name. */
    data class ArtistResult(val artist: SpotifyArtist, val libraryArtistKey: String?)

    data class Found(val songs: List<Result>, val albums: List<AlbumResult>, val artists: List<ArtistResult>)

    /** Spotify's answers, kept while the app runs; the library's copies are found anew each time (it may change). */
    private val answers = mutableMapOf<String, SpotifyFound>()

    /** Throws [IOException] (offline, [SpotifyException.RateLimited], …). */
    suspend fun search(query: String): Found {
        val key = query.trim().lowercase()
        if (key.isEmpty()) return Found(emptyList(), emptyList(), emptyList())
        val found = synchronized(answers) { answers[key] } ?: withContext(Dispatchers.IO) {
            api.search(query.trim())
        }.also { answer ->
            api.takeRequestCounts()?.let { log("search: $it") }
            synchronized(answers) { answers[key] = answer }
        }
        val matches = matcher.find(
            found.songs.map {
                RemoteSong(it.title, it.artists, it.album, it.durationMs.coerceAtLeast(0).toULong(), it.isrc)
            }
        )
        val songs = found.songs.zip(matches) { song, match ->
            Result(song, match?.takeIf { it.confidence == MatchConfidence.SURE }?.trackId)
        }
        val albums = found.albums.zip(libraryAlbums(found.albums), ::AlbumResult)
        val artists = found.artists.map { ArtistResult(it, libraryArtist(it.name)) }
        return Found(songs, albums, artists)
    }
}
