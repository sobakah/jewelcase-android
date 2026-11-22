package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spotify's songs for the Search tab (DESIGN.md §7.2), as Jewelcase asks (CONCEPT.md, *Spotify
 * in search*): each query once while the app runs, 10 songs (Development Mode's limit), each
 * with its library copy when the matcher is sure of one. A failed search is no answer: it is
 * asked again next time.
 */
class SpotifySearch(private val api: SpotifyApi, private val matcher: Matcher) {
    /** A Spotify song, with the library song it surely is (it then plays from the file). */
    data class Result(val song: SpotifySong, val libraryTrackId: Long?)

    private val answers = mutableMapOf<String, List<Result>>()

    /** Throws [IOException] (offline, [SpotifyException.RateLimited], …). */
    suspend fun songs(query: String): List<Result> {
        val key = query.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        synchronized(answers) { answers[key] }?.let { return it }
        val songs = withContext(Dispatchers.IO) { api.searchSongs(query.trim()) }
        api.takeRequestCounts()?.let { android.util.Log.i("JcSpotify", "search: $it") }
        val matches = matcher.find(
            songs.map { RemoteSong(it.title, it.artists, it.album, it.durationMs.coerceAtLeast(0).toULong(), it.isrc) }
        )
        val results = songs.zip(matches) { song, match ->
            Result(song, match?.takeIf { it.confidence == MatchConfidence.SURE }?.trackId)
        }
        synchronized(answers) { answers[key] = results }
        return results
    }
}
