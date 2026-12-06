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

    suspend fun delete(artistKey: String)

    suspend fun hasSpotifyPicture(name: String): Boolean

    suspend fun artistsWithoutPicture(foundBefore: Long, missedBefore: Long): List<ArtistEntity>

    suspend fun albumTitles(artistKey: String): List<String>
}

class RoomArtistPictureStore(private val dao: LibraryDao) : ArtistPictureStore {
    override suspend fun entry(artistKey: String) = dao.pictureEntryNow(artistKey)

    override suspend fun save(picture: ArtistPictureEntity) = dao.savePicture(picture)

    override suspend fun delete(artistKey: String) = dao.deletePicture(artistKey)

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
 * - one request a second at most, one artist at a time (an opened page's comes between the
 *   list's artists, not after them); after Deezer refuses (its quota, a 429, a 5xx) nothing for
 *   an hour; a network error ends the round.
 *
 * A picture chosen by hand ([pin]: Spotify's, one of Deezer's [candidates], or a photo) comes
 * first and is never looked up again; [reset] goes back to the automatic one.
 */
class ArtistPictures(
    private val deezer: DeezerSource,
    private val store: ArtistPictureStore,
    private val online: suspend () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
) {
    private val asking = Mutex()

    /** Held while the Artists list's round runs: one round at a time. */
    private val round = Mutex()
    private var last = Long.MIN_VALUE / 2
    private var pausedUntil = 0L
    private var listDone = false

    /** For an artist page: one artist, if due. */
    suspend fun lookUp(artist: ArtistEntity) {
        if (!online()) return
        asking.withLock {
            val entry = store.entry(artist.key)
            if (entry?.pinned == true || store.hasSpotifyPicture(artist.name) || !due(entry)) return
            try {
                ask(artist)
            } catch (_: IOException) {
                // Paused if Deezer refused; the page shows the placeholder.
            }
        }
    }

    /**
     * For the Artists list: every artist that is due, once while the app runs. Each artist takes
     * the lock on its own, so a page opened meanwhile is looked up next.
     */
    suspend fun lookUpAll() {
        if (listDone || !online()) return
        if (!round.tryLock()) return
        try {
            if (listDone) return
            val now = clock()
            val due = store.artistsWithoutPicture(now - FOUND_KEPT_MS, now - MISS_KEPT_MS)
            for (artist in due) {
                if (!online()) return
                asking.withLock {
                    // A page may have looked it up (or a picture been chosen) in between.
                    val entry = store.entry(artist.key)
                    if (entry?.pinned != true && due(entry)) ask(artist)
                }
            }
            listDone = true
        } catch (_: IOException) {
            // Again on the next run (or an hour after Deezer refused).
        } finally {
            round.unlock()
        }
    }

    /** Settings cleared the pictures found: the Artists list looks them up again. */
    fun forgetKept() {
        listDone = false
    }

    /**
     * Deezer's artists of exactly this name with a picture, best known first (one request), for
     * choosing by hand; `null` with *Online* off. Throws [IOException].
     */
    suspend fun candidates(artist: ArtistEntity): List<DeezerPick.Artist>? {
        if (!online()) return null
        return asking.withLock {
            if (clock() < pausedUntil) throw Deezer.Refused("paused")
            DeezerPick.withPictures(request { searchArtists(artist.name) }, artist.name)
                .sortedByDescending { it.fans }
        }
    }

    /** A picture chosen by hand ([source]: "spotify", "deezer" or "own"). */
    suspend fun pin(artistKey: String, url: String, source: String) =
        store.save(ArtistPictureEntity(artistKey, url, source, clock(), pinned = true))

    /** Back to the automatic picture: the choice forgotten, and looked up again. */
    suspend fun reset(artist: ArtistEntity) {
        store.delete(artist.key)
        lookUp(artist)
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
        const val SPOTIFY = "spotify"

        /** A photo chosen on the phone ([OwnArtistPictures]). */
        const val OWN = "own"
        const val INTERVAL_MS = 1_000L
        const val PAUSE_MS = 3_600_000L
        const val FOUND_KEPT_MS = 30L * 24 * 3600 * 1000
        const val MISS_KEPT_MS = 7L * 24 * 3600 * 1000
    }
}
