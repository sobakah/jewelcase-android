package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.AlbumArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The library queries on a real (in-memory) SQLite. */
@RunWith(AndroidJUnit4::class)
class LibraryDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()
    private val dao = db.dao()

    @After
    fun close() = db.close()

    private fun track(id: Long, title: String, artists: List<String> = emptyList()) = TrackEntity(
        id = id, relativePath = "p/$id.flac", documentUri = "doc:$id", lastModified = 1, size = 1, added = 1,
        coverKey = null, title = title, artist = "A", album = "X", albumArtist = "A", albumArtists = artists,
        albumArtistSort = null, disc = 1, number = id.toInt(), year = 2020, genres = listOf("K-Pop", "Pop"),
        mbAlbumId = null, mbReleaseGroupId = null, mbAlbumArtistIds = emptyList(), releaseComment = null,
        releaseType = null, compilation = false, isrc = null, barcode = null, gainTrackDb = -7.0, gainAlbumDb = null,
        peakTrack = null, peakAlbum = null, hasLyrics = false, lyricsSynced = false, hasCover = false,
        durationMs = 1000, format = "FLAC", bitrate = null, sampleRate = null, bitDepth = null, channels = null
    )

    private fun album(key: String, group: String = key, artist: String, compilation: Boolean = false) = AlbumEntity(
        key = key, groupKey = group, title = key, sortTitle = key, edition = null, artistCredit = artist,
        artistSort = artist.lowercase(), year = 2020, releaseType = "album", soundtrack = false,
        compilation = compilation, mbAlbumId = null, durationMs = 1000, trackCount = 1, coverKey = null, added = 1
    )

    @Test
    fun albumsAndArtists() = runBlocking {
        dao.upsertTracks(listOf(track(1, "b song"), track(2, "A song"), track(3, "c song")))
        assertEquals(listOf("K-Pop", "Pop"), dao.allTracks().first { it.id == 1L }.genres)
        dao.replaceLibrary(
            listOf(
                album("one", artist = "TXT"),
                album("one-ver2", group = "one", artist = "TXT"),
                album("two", artist = "txt"),
                album("mix", artist = "Various Artists", compilation = true)
            ),
            listOf(
                AlbumTrackEntity("one", 0, 1, 1),
                AlbumTrackEntity("two", 0, 2, 1),
                AlbumTrackEntity("mix", 0, 3, 1)
            ),
            listOf(
                AlbumArtistEntity("one", 0, "TXT"),
                AlbumArtistEntity("one-ver2", 0, "TXT"),
                AlbumArtistEntity("two", 0, "txt"),
                AlbumArtistEntity("mix", 0, "Various Artists")
            ),
            // As build_library makes them: one artist for both spellings, no compilation entry.
            listOf(ArtistEntity("name:txt", "TXT", "txt")),
            listOf(
                ArtistAlbumEntity("name:txt", "one", "credit", 0),
                ArtistAlbumEntity("name:txt", "one-ver2", "credit", 0),
                ArtistAlbumEntity("name:txt", "two", "credit", 0)
            ),
            listOf(ArtistTrackEntity("name:txt", 3))
        )
        // Editions show once; the grid is by artist, then title.
        assertEquals(listOf("one", "two", "mix"), dao.albums().first().map { it.key })
        // One artist for both spellings, two albums (editions counted once); no compilations.
        val artists = dao.artists().first()
        assertEquals(1, artists.size)
        assertEquals(2, artists.single().albumCount)
        // Editions show once on the artist page too.
        assertEquals(listOf("one", "two"), dao.artistAlbums("name:txt").first().map { it.album.key }.sorted())
        assertEquals(listOf(3L), dao.artistAppearsOn("name:txt").first().map { it.id })
        assertEquals("name:txt", dao.albumArtistKey("one").first())
        assertEquals("one", dao.albumTracks("one").first().single().albumKey)
        // Go to Album / Go to Artist.
        assertEquals("two", dao.albumKeyOf(2))
        assertEquals(null, dao.albumKeyOf(99))
        assertEquals("name:txt", dao.creditedArtistKey("two"))
        assertEquals(null, dao.creditedArtistKey("mix"))
        assertEquals("name:txt", dao.artistKeyNamed("txt"))
        assertEquals(null, dao.artistKeyNamed("TOMORROW X TOGETHER"))
    }
}
