package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistPictureEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDao
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the picture lookup reads and keeps (Room in the app). */
interface ArtistPictureStore {
    suspend fun entry(artistKey: String): ArtistPictureEntity?

    suspend fun save(picture: ArtistPictureEntity)

    suspend fun hasSpotifyPicture(name: String): Boolean

    suspend fun artistsWithoutPicture(foundBefore: Long, missedBefore: Long): List<ArtistEntity>

    suspend fun albumTitles(artistKey: String): List<String>
}

class RoomArtistPictureStore(private val dao: LibraryDao) : ArtistPictureStore {
    override suspend fun entry(artistKey: String) = dao.pictureEntryNow(artistKey)

    override suspend fun save(picture: ArtistPictureEntity) = dao.savePicture(picture)

    override suspend fun hasSpotifyPicture(name: String) = dao.hasSpotifyPicture(name)

    override suspend fun artistsWithoutPicture(foundBefore: Long, missedBefore: Long) =
        dao.artistsWithoutPicture(foundBefore, missedBefore)

    override suspend fun albumTitles(artistKey: String) = dao.artistAlbumTitles(artistKey)
}

/**
 * The library artists' pictures (DESIGN.md §7.3). A followed Spotify artist of the same name
 * brings theirs (no request; the queries prefer it). Else, with *Online* on, Deezer by name, as
 * Jewelcase's portraits ([DeezerPick]):
 * - asked when an artist page opens, and for the whole Artists list once while the app runs;
 * - kept: a found picture for 30 days, a miss for 7;
 * - one request a second at most, one artist at a time; after Deezer refuses (its quota, a
 *   429, a 5xx) nothing for an hour; a network error ends the round.
 */
class ArtistPictures(
    private val deezer: DeezerSource,
    private val store: ArtistPictureStore,
    private val online: suspend () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
) {
    private val asking = Mutex()
    private var last = Long.MIN_VALUE / 2
    private var pausedUntil = 0L
    private var listDone = false

    /** For an artist page: one artist, if due. */
    suspend fun lookUp(artist: ArtistEntity) {
        if (!online()) return
        asking.withLock {
            if (store.hasSpotifyPicture(artist.name) || !due(store.entry(artist.key))) return
            try {
                ask(artist)
            } catch (_: IOException) {
                // Paused if Deezer refused; the page shows the placeholder.
            }
        }
    }

    /** For the Artists list: every artist that is due, once while the app runs. */
    suspend fun lookUpAll() {
        if (listDone || !online()) return
        asking.withLock {
            if (listDone) return
            val now = clock()
            val due = store.artistsWithoutPicture(now - FOUND_KEPT_MS, now - MISS_KEPT_MS)
            try {
                for (artist in due) {
                    if (!online()) return
                    ask(artist)
                }
                listDone = true
            } catch (_: IOException) {
                // Again on the next run (or an hour after Deezer refused).
            }
        }
    }

    private fun due(entry: ArtistPictureEntity?): Boolean {
        entry ?: return true
        val age = clock() - entry.checkedAt
        return if (entry.url != null) age >= FOUND_KEPT_MS else age >= MISS_KEPT_MS
    }

    /** Deezer's answer for [artist], kept. Throws [IOException]. */
    private suspend fun ask(artist: ArtistEntity) {
        if (clock() < pausedUntil) throw Deezer.Refused("paused")
        val found = DeezerPick.withPictures(request { searchArtists(artist.name) }, artist.name)
        val wanted = if (found.size > 1) store.albumTitles(artist.key).map(DeezerPick::albumKey) else emptyList()
        val ranked = found.take(DeezerPick.COMPARED).map { candidate ->
            // One of that name, or nothing to compare: no need to ask for albums.
            val overlap = if (found.size == 1 || wanted.isEmpty()) {
                0
            } else {
                DeezerPick.albumOverlap(request { artistAlbums(candidate.id) }, wanted)
            }
            overlap to candidate
        }
        val picture = DeezerPick.pick(ranked)?.picture
        store.save(ArtistPictureEntity(artist.key, picture, if (picture != null) SOURCE else null, clock()))
    }

    private suspend fun <T> request(call: DeezerSource.() -> T): T {
        val wait = last + INTERVAL_MS - clock()
        if (wait > 0) sleep(wait)
        try {
            return withContext(Dispatchers.IO) { deezer.call() }
        } catch (e: Deezer.Refused) {
            pausedUntil = clock() + PAUSE_MS
            throw e
        } finally {
            last = clock()
        }
    }

    companion object {
        const val SOURCE = "deezer"
        const val INTERVAL_MS = 1_000L
        const val PAUSE_MS = 3_600_000L
        const val FOUND_KEPT_MS = 30L * 24 * 3600 * 1000
        const val MISS_KEPT_MS = 7L * 24 * 3600 * 1000
    }
}
