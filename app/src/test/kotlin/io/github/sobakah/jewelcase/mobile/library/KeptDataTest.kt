package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.AutoRomanizedEntity
import io.github.sobakah.jewelcase.mobile.library.db.KeptDao
import io.github.sobakah.jewelcase.mobile.library.db.KeptRows
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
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

        override suspend fun clearLyrics(before: Long) {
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

        override suspend fun romanized(key: String): AutoRomanizedEntity? = null

        override suspend fun saveRomanized(romanized: AutoRomanizedEntity) = Unit
    }

    private val now = 400L * 24 * 3600 * 1000
    private val dao = RecordingDao()
    private val thumbnails = Files.createTempDirectory("thumbs").toFile().apply { deleteOnExit() }
    private val images = Files.createTempDirectory("images").toFile().apply { deleteOnExit() }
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
        // Spotify's three tables, lyrics, romanized, about, pictures: 7 rows; a copy; an image.
        assertEquals(KeptAmount(9, 700 + 10 + 20), kept.total())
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
            listOf("album songs", "track links", "releases", "lyrics", "romanized", "about", "pictures"),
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
}
