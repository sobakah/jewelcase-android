package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.Converters
import io.github.sobakah.jewelcase.mobile.library.db.PlayArtistFoundEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaySongFoundEntity
import io.github.sobakah.jewelcase.mobile.library.db.ShelfDao
import io.github.sobakah.jewelcase.mobile.library.db.StatsDao
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyException
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySong
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The play log's images ([StatsDao] in the app). */
interface PlayPictureStore {
    suspend fun fillKnownImages()

    /** Those of these Spotify songs still without an image, unless Spotify had none lately. */
    suspend fun withoutImage(uris: List<String>): List<String>

    /** What Spotify told; [imageUrl] null: it has none. [artists] go to the song's plays. */
    suspend fun setSong(uri: String, imageUrl: String?, durationMs: Long, artists: List<String> = emptyList())

    /** Whether nothing is known of this artist's picture, nor that there's none. */
    suspend fun withoutPicture(artist: String): Boolean

    suspend fun setArtist(name: String, imageUrl: String?)
}

class RoomPlayPictureStore(
    private val stats: StatsDao,
    private val shelf: ShelfDao,
    private val clock: () -> Long = System::currentTimeMillis
) : PlayPictureStore {
    override suspend fun fillKnownImages() = stats.fillKnownImages()

    override suspend fun withoutImage(uris: List<String>): List<String> {
        val without = stats.playsWithoutImage().mapTo(HashSet()) { it.uri }
        val found = stats.songsFound(clock() - MISS_KEPT_MS).toHashSet()
        return uris.filter { it in without && it !in found }
    }

    override suspend fun setSong(uri: String, imageUrl: String?, durationMs: Long, artists: List<String>) {
        stats.saveFound(PlaySongFoundEntity(uri, imageUrl, durationMs, clock()))
        if (artists.isNotEmpty()) {
            stats.setPlayArtists(uri, artists.joinToString(", "), Converters().fromList(artists))
        }
    }

    override suspend fun withoutPicture(artist: String): Boolean {
        // Known by name only (what was kept is cleared): looked for as any other.
        if (shelf.knownNamed(artist).first()?.imageUrl != null) return false
        val found = stats.artistFound(artist) ?: return true
        return found.imageUrl == null && found.keptAt < clock() - MISS_KEPT_MS
    }

    override suspend fun setArtist(name: String, imageUrl: String?) =
        stats.saveFound(PlayArtistFoundEntity(name, imageUrl, clock()))

    companion object {
        /** A song or artist without a picture is asked about again after this. */
        const val MISS_KEPT_MS = 30L * 24 * 3600 * 1000
    }
}

/**
 * Finds the pictures missing where plays are shown (the statistics, *Your Most Played*;
 * DESIGN.md §10.1): first in what the phone keeps, then one request to Spotify per song or
 * artist. The answers are kept, also that there is no picture, until Spotify's data goes
 * (`KeptKind.Spotify`).
 */
class PlayPictures(
    private val store: PlayPictureStore,
    /** Whether Spotify can be asked. */
    private val connected: () -> Boolean,
    /** A Spotify song by its ID; throws [IOException]. */
    private val song: (String) -> SpotifySong?,
    /** A Spotify artist's picture by their name, null: none; throws [IOException]. */
    private val artist: suspend (String) -> String?,
    /** Whether names may be looked up online (Settings → *Online*). */
    private val online: suspend () -> Boolean
) {
    private val asking = Mutex()

    /** Those Spotify refused to tell about: not asked again while the app runs. */
    private val refused = HashSet<String>()

    /** The images of these Spotify songs, while [shown] (the page is still there). */
    suspend fun songs(uris: List<String>, shown: () -> Boolean = { true }) {
        if (uris.isEmpty()) return
        asking.withLock {
            store.fillKnownImages()
            val missing = store.withoutImage(uris.distinct()).filter { it.startsWith(TRACK) }
            each(missing, shown) { uri ->
                val found = try {
                    withContext(Dispatchers.IO) { song(uri.removePrefix(TRACK)) }
                } catch (e: SpotifyException.Status) {
                    if (e.status != 404) throw e
                    null // The song is gone: that's kept too.
                }
                store.setSong(uri, found?.imageUrl, found?.durationMs ?: 0, found?.artists.orEmpty())
            }
        }
    }

    /** The pictures of these artists, who aren't in the library. */
    suspend fun artists(names: List<String>, shown: () -> Boolean = { true }) {
        if (names.isEmpty() || !online()) return
        asking.withLock {
            each(names, shown) { name -> if (store.withoutPicture(name)) store.setArtist(name, artist(name)) }
        }
    }

    private suspend fun each(wanted: List<String>, shown: () -> Boolean, ask: suspend (String) -> Unit) {
        for (one in wanted) {
            if (!shown() || !connected()) return
            if (one in refused) continue
            try {
                ask(one)
            } catch (e: SpotifyException.Status) {
                // About this one only: the others are asked.
                if (e.status !in 400..499) return
                refused += one
            } catch (_: IOException) {
                // No connection, or Spotify asks to wait: again when the page opens next.
                return
            }
        }
    }

    private companion object {
        const val TRACK = "spotify:track:"
    }
}
