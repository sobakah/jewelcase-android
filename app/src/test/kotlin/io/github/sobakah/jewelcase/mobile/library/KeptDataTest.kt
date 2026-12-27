package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import io.github.sobakah.jewelcase.mobile.library.db.KeptDao
import io.github.sobakah.jewelcase.mobile.library.db.KeptRows
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** *Kept on This Phone*: the total, and *Clear Older Data* reaching every kind with one time. */
class KeptDataTest {
    /** Each kind has one entry of 100 bytes; clears are written down with their time. */
    private class RecordingDao : KeptDao {
        val cleared = mutableListOf<Pair<String, Long>>()
        private val one = KeptRows(1, 100)

        override suspend fun albumSongs(before: Long) = one

        override suspend fun trackLinks(before: Long) = one

        override suspend fun releases(before: Long) = one

        override suspend fun deleteAlbumSongs(before: Long) {
            cleared += "album songs" to before
        }

        override suspend fun deleteTrackLinks(before: Long) {
            cleared += "track links" to before
        }

        override suspend fun deleteReleases(before: Long) {
            cleared += "releases" to before
        }

        override suspend fun forgetReleasesRead(before: Long) = Unit

        override suspend fun lyrics(before: Long) = one

        /** Runs while the lyrics are cleared. */
        var whileClearing: suspend () -> Unit = {}

        override suspend fun clearLyrics(before: Long) {
            whileClearing()
            cleared += "lyrics" to before
        }

        override suspend fun romanizedRows(before: Long) = one

        override suspend fun clearRomanized(before: Long) {
            cleared += "romanized" to before
        }

        override suspend fun about(before: Long) = one

        override suspend fun clearAbout(before: Long) {
            cleared += "about" to before
        }

        override suspend fun pictures(before: Long) = one

        override suspend fun clearPictures(before: Long) {
            cleared += "pictures" to before
        }

        override suspend fun popularMatches(before: Long) = one

        override suspend fun deletePopularMatches(before: Long) {
            cleared += "popular matches" to before
        }

        override suspend fun playPictures(before: Long) = one

        override suspend fun deleteSongsFound(before: Long) {
            cleared += "songs found" to before
        }

        override suspend fun deleteArtistsFound(before: Long) {
            cleared += "artists found" to before
        }

        override suspend fun versions(before: Long) = one

        override suspend fun deleteVersions(before: Long) {
            cleared += "versions" to before
        }

        override suspend fun deleteUnusedAlbums() = Unit

        override suspend fun forgetUnusedArtistsDetails() = Unit

        override suspend fun popular(before: Long) = one

        override suspend fun deletePopular(before: Long) {
            cleared += "popular" to before
        }

        override suspend fun deleteDeezerArtists(before: Long) {
            cleared += "deezer artists" to before
        }

        override suspend fun romanized(key: String): AutoRomanizedEntity? = null

        override suspend fun saveRomanized(romanized: AutoRomanizedEntity) = Unit
    }

    private val now = 400L * 24 * 3600 * 1000
    private val dao = RecordingDao()
    private val thumbnails = Files.createTempDirectory("thumbs").toFile()
    private val images = Files.createTempDirectory("images").toFile()

    @After
    fun clean() {
        thumbnails.deleteRecursively()
        images.deleteRecursively()
    }

    private var imagesClearedWhole = false
    private val forgotten = mutableListOf<KeptKind>()
    private val kept = KeptData(
        dao,
        KeptFiles { thumbnails },
        KeptFiles { images },
        clearAllImages = { imagesClearedWhole = true },
        clock = { now },
        forget = { forgotten += it }
    )

    private fun file(folder: File, name: String, ageDays: Long) = File(folder, name).apply {
        writeBytes(ByteArray(10))
        setLastModified(now - ageDays * 24 * 3600 * 1000)
    }

    @Test
    fun theTotalIsEveryKindTogether() = runBlocking {
        file(thumbnails, "t", 1)
        file(images, "i.0", 1)
        file(images, "i.1", 1)
        // Spotify's six kinds of rows, lyrics, romanized, about, pictures, popular: 11 rows; a copy; an image.
        assertEquals(KeptAmount(13, 1100 + 10 + 20), kept.total())
    }

    @Test
    fun olderDataGoesFromEveryKindAndTheNewerStays() = runBlocking {
        file(thumbnails, "old", 40)
        file(thumbnails, "new", 2)
        file(images, "old.0", 40)
        file(images, "new.0", 2)
        kept.clearOlder(KeptAge.Month)

        val monthAgo = now - KeptAge.Month.ms
        assertEquals(
            listOf(
                "popular matches", "songs found", "artists found", "album songs", "track links", "releases",
                "versions", "lyrics", "romanized", "about", "pictures", "popular", "deezer artists"
            ),
            dao.cleared.map { it.first }
        )
        assertEquals(setOf(monthAgo), dao.cleared.map { it.second }.toSet())
        assertEquals(listOf("new"), thumbnails.list()!!.toList())
        assertEquals(listOf("new.0"), images.list()!!.toList())
        // Only part of Coil's cache: its files, not the whole cache.
        assertEquals(false, imagesClearedWhole)
        assertEquals(KeptKind.entries, forgotten)
    }

    @Test
    fun aKindClearedWholeClearsCoilsCacheItsOwnWay() = runBlocking {
        kept.clear(KeptKind.Pictures)
        assertEquals(true, imagesClearedWhole)
        kept.clear(KeptKind.Lyrics)
        assertEquals(listOf("lyrics" to Long.MAX_VALUE), dao.cleared)
    }

    @Test
    fun spotifysOlderDataExpiresAndTheRestStays() = runBlocking {
        file(images, "old.0", 40)
        file(images, "new.0", 2)
        file(thumbnails, "old", 40)
        // Spotify's six kinds (one entry each in the fake) and the old picture.
        assertEquals(7, kept.expireSpotify(SpotifyKeep.Month))

        val monthAgo = now - 30L * 24 * 3600 * 1000
        assertEquals(
            listOf(
                "popular matches" to monthAgo,
                "songs found" to monthAgo,
                "artists found" to monthAgo,
                "album songs" to monthAgo,
                "track links" to monthAgo,
                "releases" to monthAgo,
                "versions" to monthAgo
            ),
            dao.cleared
        )
        assertEquals(listOf("new.0"), images.list()!!.toList())
        // The library's cover copies aren't Spotify's.
        assertEquals(listOf("old"), thumbnails.list()!!.toList())
        assertEquals(listOf(KeptKind.Spotify, KeptKind.Pictures), forgotten)
    }

    @Test
    fun keptForGoodNothingExpires() = runBlocking {
        file(images, "old.0", 400)
        assertEquals(0, kept.expireSpotify(SpotifyKeep.ForGood))
        assertEquals(emptyList<Pair<String, Long>>(), dao.cleared)
        assertEquals(listOf("old.0"), images.list()!!.toList())
    }

    @Test
    fun storedDaysShowAsAChoice() {
        SpotifyKeep.entries.forEach { assertEquals(it, SpotifyKeep.fromDays(it.days)) }
        assertEquals(SpotifyKeep.Month, SpotifyKeep.fromDays(null))
        assertEquals(SpotifyKeep.Month, SpotifyKeep.fromDays(14))
        assertEquals(SpotifyKeep.ForGood, SpotifyKeep.fromDays(200))
    }

    @Test
    fun clearingGoesOnWhenSettingsCloses() = runBlocking {
        val reached = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        dao.whileClearing = {
            reached.complete(Unit)
            closed.await()
        }
        val clearing = launch(Dispatchers.Default) { kept.clearOlder(KeptAge.Month) }
        reached.await()
        clearing.cancel()
        closed.complete(Unit)
        clearing.join()
        assertEquals("deezer artists", dao.cleared.last().first)
        assertEquals(KeptKind.entries, forgotten)
    }
}
