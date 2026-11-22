package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.AlbumArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The shelves' queries on a real (in-memory) SQLite (CONCEPT.md §9.8). */
@RunWith(AndroidJUnit4::class)
class ShelfDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()
    private val shelf = db.shelfDao()

    @After
    fun close() = db.close()

    private fun album(id: String, saved: Int?, inLibrary: Boolean = false) = SpotifyAlbumEntity(
        id = id, name = "Album $id", artists = listOf("X"), artistIds = listOf("x"), year = 2024, albumType = "album",
        trackCount = 10, imageUrl = null, largeImageUrl = null, upc = null, savedPosition = saved, inLibrary = inLibrary
    )

    private fun track(id: Long, barcode: String?) = TrackEntity(
        id = id, relativePath = "p/$id.flac", documentUri = "doc:$id", lastModified = 1, size = 1, added = 1,
        coverKey = null, title = "T$id", artist = "A", album = "X", albumArtist = "A", albumArtists = emptyList(),
        albumArtistSort = null, disc = 1, number = id.toInt(), year = 2020, genres = emptyList(), mbAlbumId = null,
        mbReleaseGroupId = null, mbAlbumArtistIds = emptyList(), releaseComment = null, releaseType = null,
        compilation = false, isrc = null, barcode = barcode, gainTrackDb = null, gainAlbumDb = null, peakTrack = null,
        peakAlbum = null, hasLyrics = false, lyricsSynced = false, hasCover = false, durationMs = 1000, format = "FLAC",
        bitrate = null, sampleRate = null, bitDepth = null, channels = null
    )

    @Test
    fun theShelfLeavesOutTheLibrarysAlbumsAndReleasesKeepTheirOrder() = runBlocking {
        shelf.replaceSaved(listOf(album("b", 1), album("a", 0), album("in", 2, inLibrary = true)))
        shelf.upsertAlbums(listOf(album("r1", null), album("r2", null)))
        assertEquals(listOf("a", "b"), shelf.savedAlbums().first().map { it.id })

        shelf.upsertArtists(listOf(SpotifyArtistEntity("x", "IVE", null, emptyList(), followedPosition = 0)))
        shelf.insertReleases(listOf(SpotifyArtistReleaseEntity("x", 0, "r2"), SpotifyArtistReleaseEntity("x", 1, "r1")))
        assertEquals(listOf("r2", "r1"), shelf.releases("x").first().map { it.id })
        assertEquals("x", shelf.followedNamed("ive").first()?.id)
        // A followed artist before one only opened, of the same name.
        shelf.upsertArtists(listOf(SpotifyArtistEntity("y", "IVE", null, emptyList(), followedPosition = null)))
        assertEquals("x", shelf.spotifyArtistIdNamed("Ive"))
        assertEquals(null, shelf.spotifyArtistIdNamed("aespa"))

        // A new list of saved albums: the old ones stay as albums, but not saved.
        shelf.replaceSaved(listOf(album("c", 0)))
        assertEquals(listOf("c"), shelf.savedAlbums().first().map { it.id })
        assertEquals(null, shelf.albumNow("a")?.savedPosition)
    }

    @Test
    fun theLibrarysAlbumFactsWithTheirBarcode() = runBlocking {
        db.dao().upsertTracks(listOf(track(1, null), track(2, "8804775253576"), track(3, "")))
        db.dao().replaceLibrary(
            listOf(
                AlbumEntity(
                    key = "k", groupKey = "k", title = "I've IVE", sortTitle = "ive", edition = null,
                    artistCredit = "IVE", artistSort = "ive", year = 2023, releaseType = "album", soundtrack = false,
                    compilation = false, mbAlbumId = null, durationMs = 3000, trackCount = 3, coverKey = null, added = 1
                )
            ),
            listOf(AlbumTrackEntity("k", 0, 1, 1), AlbumTrackEntity("k", 1, 2, 1), AlbumTrackEntity("k", 2, 3, 1)),
            listOf(AlbumArtistEntity("k", 0, "IVE")),
            emptyList(),
            emptyList(),
            emptyList()
        )
        val facts = shelf.libraryAlbumFacts().single()
        assertEquals("8804775253576", facts.barcode)
        assertEquals(3, facts.trackCount)
        assertEquals(listOf("IVE"), shelf.libraryAlbumArtists().map { it.name })
    }
}
