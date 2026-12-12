package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.StatsDao
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyException
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySong
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The play log's images ([StatsDao] in the app). */
interface PlayPictureStore {
    suspend fun fillKnownImages()

    /** Those of these Spotify songs still without an image. */
    suspend fun withoutImage(uris: List<String>): List<String>

    suspend fun setSong(uri: String, imageUrl: String?, durationMs: Long)
}

class RoomPlayPictureStore(private val stats: StatsDao) : PlayPictureStore {
    override suspend fun fillKnownImages() = stats.fillKnownImages()

    override suspend fun withoutImage(uris: List<String>): List<String> {
        val without = stats.playsWithoutImage().mapTo(HashSet()) { it.uri }
        return uris.filter { it in without }
    }

    override suspend fun setSong(uri: String, imageUrl: String?, durationMs: Long) =
        stats.setSong(uri, imageUrl, durationMs)
}

/**
 * Finds the pictures missing where plays are shown (the statistics, *Your Most Played*;
 * DESIGN.md §10.1): first in what the phone keeps, then one request to Spotify per song or
 * artist, each asked once while the app runs. The answers are kept.
 */
class PlayPictures(
    private val store: PlayPictureStore,
    /** Whether Spotify can be asked. */
    private val connected: () -> Boolean,
    /** A Spotify song by its ID; throws [IOException]. */
    private val song: (String) -> SpotifySong?,
    /** Looks up and keeps a Spotify artist by name; throws [IOException]. */
    private val artist: suspend (String) -> Unit,
    /** Whether names may be looked up online (Settings → *Online*). */
    private val online: suspend () -> Boolean
) {
    private val asking = Mutex()
    private val asked = HashSet<String>()

    /** The images of these Spotify songs, while [shown] (the page is still there). */
    suspend fun songs(uris: List<String>, shown: () -> Boolean = { true }) {
        if (uris.isEmpty()) return
        asking.withLock {
            store.fillKnownImages()
            val missing = store.withoutImage(uris.distinct()).filter { it.startsWith(TRACK) }
            each(missing, shown) { uri ->
                val found = withContext(Dispatchers.IO) { song(uri.removePrefix(TRACK)) } ?: return@each
                if (found.imageUrl != null || found.durationMs > 0) {
                    store.setSong(uri, found.imageUrl, found.durationMs)
                }
            }
        }
    }

    /** The pictures of these artists, who aren't in the library. */
    suspend fun artists(names: List<String>, shown: () -> Boolean = { true }) {
        if (names.isEmpty() || !online()) return
        asking.withLock { each(names, shown) { artist(it) } }
    }

    private suspend fun each(wanted: List<String>, shown: () -> Boolean, ask: suspend (String) -> Unit) {
        for (one in wanted) {
            if (!shown() || !connected()) return
            if (!asked.add(one)) continue
            try {
                ask(one)
            } catch (e: SpotifyException.Status) {
                // About this one only (a song that's gone): the others are asked.
                if (e.status in 400..499) continue
                asked -= one
                return
            } catch (_: IOException) {
                // No connection, or Spotify asks to wait: again when the page opens next.
                asked -= one
                return
            } catch (e: CancellationException) {
                asked -= one
                throw e
            }
        }
    }

    private companion object {
        const val TRACK = "spotify:track:"
    }
}
