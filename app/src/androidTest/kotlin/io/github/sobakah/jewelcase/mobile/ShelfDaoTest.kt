package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.AlbumArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistPictureEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.libraryTrack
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

    private fun track(id: Long, barcode: String?) = libraryTrack(id).copy(barcode = barcode)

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
        assertEquals("x", shelf.knownNamed("Ive").first()?.id)
        assertEquals(null, shelf.knownNamed("aespa").first())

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

    @Test
    fun artistPicturesComeFromAFollowedSpotifyArtistElseDeezer() = runBlocking {
        val dao = db.dao()
        fun albumOf(key: String, artist: String) = AlbumEntity(
            key = key, groupKey = key, title = "Album $key", sortTitle = key, edition = null,
            artistCredit = artist, artistSort = artist, year = 2023, releaseType = "album", soundtrack = false,
            compilation = false, mbAlbumId = null, durationMs = 3000, trackCount = 1, coverKey = null, added = 1
        )
        dao.replaceLibrary(
            listOf(albumOf("k1", "IVE"), albumOf("k2", "aespa"), albumOf("k3", "Nobody")),
            emptyList(),
            emptyList(),
            listOf(
                ArtistEntity("name:ive", "IVE", "ive"),
                ArtistEntity("name:aespa", "aespa", "aespa"),
                ArtistEntity("name:nobody", "Nobody", "nobody")
            ),
            listOf(
                ArtistAlbumEntity("name:ive", "k1", "credit", 0),
                ArtistAlbumEntity("name:aespa", "k2", "credit", 0),
                ArtistAlbumEntity("name:nobody", "k3", "credit", 0)
            ),
            emptyList()
        )
        shelf.upsertArtists(listOf(SpotifyArtistEntity("x", "ive", "https://spotify/ive", emptyList(), 0)))
        dao.savePicture(ArtistPictureEntity("name:ive", "https://deezer/ive", "deezer", 10))
        dao.savePicture(ArtistPictureEntity("name:aespa", "https://deezer/aespa", "deezer", 10))
        dao.savePicture(ArtistPictureEntity("name:nobody", null, null, 10))

        val pictures = dao.artists().first().associate { it.name to it.imageUrl }
        // The followed Spotify artist's picture wins over Deezer's.
        assertEquals(
            mapOf("IVE" to "https://spotify/ive", "aespa" to "https://deezer/aespa", "Nobody" to null),
            pictures
        )
        assertEquals("https://deezer/aespa", dao.searchArtists("aes").first().single().imageUrl)
        assertEquals("https://spotify/ive", dao.artistPicture("name:ive").first())
        assertEquals(true, dao.hasSpotifyPicture("Ive"))
        // Due: a found one checked before 20 and a miss before 5: only aespa (IVE has Spotify's).
        assertEquals(listOf("aespa"), dao.artistsWithoutPicture(20, 5).map { it.name })
        assertEquals(listOf("aespa", "Nobody"), dao.artistsWithoutPicture(20, 20).map { it.name })
        assertEquals(listOf("Album k2"), dao.artistAlbumTitles("name:aespa"))

        // A picture chosen by hand comes first, even before Spotify's, and is never due.
        dao.savePicture(ArtistPictureEntity("name:ive", "file:///own.jpg", "own", 10, pinned = true))
        assertEquals("file:///own.jpg", dao.artistPicture("name:ive").first())
        dao.savePicture(ArtistPictureEntity("name:aespa", "https://deezer/other", "deezer", 10, pinned = true))
        assertEquals(emptyList<String>(), dao.artistsWithoutPicture(20, 5).map { it.name })
        dao.deletePicture("name:aespa")
        assertEquals(null, dao.pictureEntryNow("name:aespa"))
    }

    @Test
    fun disconnectingLeavesOnlyTheArtistsNames() = runBlocking {
        val joint = "Earth, Wind & Fire"
        shelf.replaceSaved(listOf(album("a", 0)))
        shelf.upsertArtists(
            listOf(
                SpotifyArtistEntity("f", joint, "f.jpg", listOf("funk"), 0, releasesReadAt = 5, releasesTotal = 1),
                SpotifyArtistEntity("o", "Opened", "o.jpg", listOf("pop"), null)
            )
        )
        shelf.insertReleases(listOf(SpotifyArtistReleaseEntity("f", 0, "a")))
        shelf.forgetAccount()
        assertEquals(
            listOf(
                SpotifyArtistEntity("f", joint, null, emptyList(), null),
                SpotifyArtistEntity("o", "Opened", null, emptyList(), null)
            ),
            shelf.allArtists().sortedBy { it.id }
        )
        assertEquals(0, shelf.releaseCount("f"))
        assertEquals(emptyList<SpotifyAlbumEntity>(), shelf.allAlbums())
        // The statistics keep the joint name whole by it.
        assertEquals(listOf(joint, "Opened"), db.statsDao().artistNames().sorted())
    }

    @Test
    fun savedAndFollowedJustNowComeFirstAndGoAgain() = runBlocking {
        shelf.replaceSaved(listOf(album("a", 0), album("b", 1)))
        shelf.upsertAlbums(listOf(album("new", null)))
        shelf.saveFirst("new")
        assertEquals(listOf("new", "a", "b"), shelf.savedAlbums().first().map { it.id })
        // Saved already: it keeps its place.
        shelf.saveFirst("b")
        assertEquals(listOf("new", "a", "b"), shelf.savedAlbums().first().map { it.id })
        shelf.unsave("a")
        assertEquals(listOf("new", "b"), shelf.savedAlbums().first().map { it.id })

        shelf.upsertArtists(
            listOf(
                SpotifyArtistEntity("f", "IVE", null, emptyList(), followedPosition = 0),
                SpotifyArtistEntity("n", "aespa", null, emptyList(), followedPosition = null),
                SpotifyArtistEntity("n2", "IVE", null, emptyList(), followedPosition = null)
            )
        )
        assertEquals("f", shelf.knownNamed("ive").first()?.id)
        assertEquals("n", shelf.knownNamed("AESPA").first()?.id)
        shelf.followFirst("n")
        assertEquals(listOf("n", "f"), shelf.followedArtists().first().map { it.id })
        shelf.unfollow("f")
        assertEquals(listOf("n"), shelf.followedArtists().first().map { it.id })
        // Not followed any more, still known: the library artist's page still offers Follow.
        assertEquals("n", shelf.knownNamed("aespa").first()?.id)
        shelf.unfollow("n")
        assertEquals("n", shelf.knownNamed("aespa").first()?.id)
        // Two unfollowed artists called IVE (choosing a picture keeps every one of the name):
        // Follow would pick one at random, so none is offered.
        assertEquals(null, shelf.knownNamed("IVE").first())
    }

    /** Names stay when what's kept is cleared: namesakes hid the artist opened since, for good. */
    @Test
    fun namesakesOfWhomOnlyTheNameIsLeftDontHideAnArtist() = runBlocking {
        fun artist(id: String, picture: String?) = SpotifyArtistEntity(id, "IVE", picture, emptyList(), null)
        shelf.upsertArtists(listOf(artist("a", null)))
        assertEquals("a", shelf.knownNamed("ive").first()?.id)
        shelf.upsertArtists(listOf(artist("b", null)))
        assertEquals(null, shelf.knownNamed("ive").first())
        shelf.upsertArtists(listOf(artist("b", "b.jpg")))
        assertEquals("b", shelf.knownNamed("ive").first()?.id)
        shelf.upsertArtists(listOf(artist("a", "a.jpg")))
        assertEquals(null, shelf.knownNamed("ive").first())
        shelf.followFirst("a")
        assertEquals(artist("a", "a.jpg").copy(followedPosition = -1), shelf.knownNamed("ive").first())
    }
}
