package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.AlbumArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryAlbumFactsRow
import io.github.sobakah.jewelcase.mobile.library.db.ShelfDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistReleaseEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spotify's saved albums, followed artists and releases (CONCEPT.md §9.8) against a stand-in. */
class SpotifyShelvesTest {
    private val spotify = FakeSpotify()
    private var now = 1_000_000_000_000L

    private val tokens = object : TokenStore {
        override fun load() = StoredTokens("AT", "RT", expiresAt = Long.MAX_VALUE)

        override fun save(tokens: StoredTokens) = Unit

        override fun clear() = Unit
    }
    private val api = SpotifyApi(tokens, SpotifyAuth(), apiBase = spotify.base, clock = { now }, sleep = {})

    /** Room's part, in memory; the library has one album. */
    private val dao = object : ShelfDao {
        val albums = linkedMapOf<String, SpotifyAlbumEntity>()
        val artists = linkedMapOf<String, SpotifyArtistEntity>()
        val releases = mutableListOf<SpotifyArtistReleaseEntity>()

        override fun savedAlbums(): Flow<List<SpotifyAlbumEntity>> = flowOf(saved())

        fun saved() = albums.values.filter { it.savedPosition != null && !it.inLibrary }.sortedBy { it.savedPosition }

        override suspend fun allAlbums() = albums.values.toList()

        override fun album(id: String) = flowOf(albums[id])

        override suspend fun albumNow(id: String) = albums[id]

        override suspend fun upsertAlbums(albums: List<SpotifyAlbumEntity>) = albums.forEach { this.albums[it.id] = it }

        override suspend fun clearSaved() = albums.replaceAll { _, a -> a.copy(savedPosition = null) }

        override suspend fun setInLibrary(id: String, inLibrary: Boolean) {
            albums[id]?.let { albums[id] = it.copy(inLibrary = inLibrary) }
        }

        override fun followedArtists() = flowOf(artists.values.filter { it.followedPosition != null })

        override suspend fun allArtists() = artists.values.toList()

        override fun artist(id: String) = flowOf(artists[id])

        override suspend fun artistNow(id: String) = artists[id]

        override fun followedNamed(name: String) = flowOf(artists.values.firstOrNull { it.name == name })

        override suspend fun upsertArtists(artists: List<SpotifyArtistEntity>) = artists.forEach {
            this.artists[it.id] =
                it
        }

        override suspend fun clearFollowed() = artists.replaceAll { _, a -> a.copy(followedPosition = null) }

        override suspend fun setReleasesRead(id: String, readAt: Long, total: Int) {
            artists[id]?.let { artists[id] = it.copy(releasesReadAt = readAt, releasesTotal = total) }
        }

        override fun releases(artistId: String) = flowOf(
            releases.filter {
                it.artistId == artistId
            }.sortedBy { it.position }.mapNotNull { albums[it.albumId] }
        )

        override suspend fun releaseCount(artistId: String) = releases.count { it.artistId == artistId }

        override suspend fun clearReleases(artistId: String) {
            releases.removeAll { it.artistId == artistId }
        }

        override suspend fun insertReleases(releases: List<SpotifyArtistReleaseEntity>) {
            this.releases += releases
        }

        override suspend fun libraryAlbumFacts() =
            listOf(LibraryAlbumFactsRow("k1", "In the Library", 2024, 10, barcode = "0000111122223"))

        override suspend fun libraryAlbumArtists() = listOf(AlbumArtistEntity("k1", 0, "Artist"))

        override suspend fun deleteAlbums() = albums.clear()

        override suspend fun deleteArtists() = artists.clear()

        override suspend fun deleteReleases() = releases.clear()
    }

    private var signature: String? = null
    private val shelves = SpotifyShelves(
        api,
        dao,
        object : ShelfMemory {
            override suspend fun savedAlbumsSignature() = signature

            override suspend fun setSavedAlbumsSignature(signature: String?) {
                this@SpotifyShelvesTest.signature = signature
            }
        },
        clock = { now }
    )

    @After
    fun stop() = spotify.close()

    @Test
    fun savedAlbumsAreReadOnlyWhenTheirFirstPageChangesAndTheLibrarysAreMarked() = runBlocking {
        spotify.savedAlbums += FakeSpotify.album("s1", "New One")
        // The same release as the library's by its barcode, whatever Spotify calls it.
        spotify.savedAlbums += FakeSpotify.album("s2", "In the Library (Deluxe)", upc = "0000111122223")
        spotify.savedAlbums += FakeSpotify.album("s3", "Older")
        val result = shelves.sync()
        assertEquals(3, result.savedAlbums)
        assertTrue(result.albumsRead)
        assertEquals(listOf("s1", "s3"), dao.saved().map { it.id })

        spotify.requests.clear()
        val again = shelves.sync()
        assertEquals(false, again.albumsRead)
        // One request for the first page (2 a page here), none for the rest.
        assertEquals(1, spotify.requests.count { it.startsWith("GET /v1/me/albums") })

        spotify.savedAlbums.add(0, FakeSpotify.album("s0", "Just Saved"))
        assertTrue(shelves.sync().albumsRead)
        assertEquals(listOf("s0", "s1", "s3"), dao.saved().map { it.id })
    }

    @Test
    fun followedArtistsPageByCursorAndAnOldLoginIsNoError() = runBlocking {
        repeat(5) { spotify.followed += FakeSpotify.artist("f$it", "Artist $it") }
        assertEquals(5, shelves.sync().followedArtists)
        assertEquals((0..4).map { "f$it" }, dao.artists.values.sortedBy { it.followedPosition }.map { it.id })

        // A login from before user-follow-read: Spotify answers 403.
        spotify.interruptsFor["/v1/me/following"] = 403 to null
        assertNull(shelves.sync().followedArtists)
    }

    @Test
    fun anArtistsReleasesAPageWhenOpenedKeptAWeekThenAllOrAgain() = runBlocking {
        spotify.releases["r"] = (1..25).map { FakeSpotify.album("r$it") }
        spotify.pageSize = 10
        shelves.releases("r")
        assertEquals((1..10).map { "r$it" }, dao.releases.sortedBy { it.position }.map { it.albumId })
        assertEquals(25, dao.artists.getValue("r").releasesTotal)

        spotify.requests.clear()
        now += SpotifyShelves.WEEK_MS - 1
        shelves.releases("r")
        assertEquals(0, spotify.apiRequests().size)

        shelves.releases("r", all = true)
        assertEquals(25, dao.releases.size)
        assertEquals(3, spotify.requests.count { it.contains("/albums") })

        // Again: as many as are kept.
        spotify.requests.clear()
        shelves.releases("r", force = true)
        assertEquals(25, dao.releases.size)
        assertEquals(3, spotify.requests.count { it.contains("/albums") })
    }

    @Test
    fun anAlbumsSongsOnceWhileTheAppRuns() = runBlocking {
        spotify.pageSize = 2
        spotify.albums["x"] = FakeSpotify.album("x", tracks = 3) to listOf(
            FakeSpotify.albumTrack("t1", "One", 1),
            FakeSpotify.albumTrack("t2", "Two", 2),
            FakeSpotify.albumTrack("t3", "Three", 1, disc = 2)
        )
        val songs = shelves.albumSongs("x")
        assertEquals(listOf("One", "Two", "Three"), songs.map { it.song.title })
        assertEquals(listOf(1, 1, 2), songs.map { it.disc })
        assertEquals("Album x", songs[0].song.album)
        spotify.requests.clear()
        shelves.albumSongs("x")
        assertEquals(0, spotify.apiRequests().size)
    }
}
