package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumSongsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spotify's saved albums, followed artists and releases (CONCEPT.md §9.8) against a stand-in. */
class SpotifyShelvesTest {
    private val spotify = FakeSpotify()
    private var now = 1_000_000_000_000L

    private val api = spotify.api(clock = { now })

    /** Room's part, in memory; the library has one album. */
    private val dao = FakeShelfDao()

    private var signature: String? = null
    private val memory = object : ShelfMemory {
        override suspend fun savedAlbumsSignature() = signature

        override suspend fun setSavedAlbumsSignature(signature: String?) {
            this@SpotifyShelvesTest.signature = signature
        }
    }
    private val shelves = SpotifyShelves(api, dao, memory, clock = { now })

    /** Shelves asking another stand-in (one answering side by side, say), on the same DAO. */
    private fun shelvesOn(fake: FakeSpotify) = SpotifyShelves(
        fake.api(clock = { now }),
        dao,
        memory,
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

    @Test
    fun anAlbumsSongsAreKeptAcrossStartsForNinetyDays() = runBlocking {
        spotify.albums["x"] = FakeSpotify.album("x", tracks = 2) to listOf(
            FakeSpotify.albumTrack("t1", "One", 1),
            FakeSpotify.albumTrack("t2", "Two", 2, disc = 2)
        )
        val first = shelves.albumSongs("x")
        spotify.requests.clear()
        // The next start: nothing in memory, the database has them.
        assertEquals(first, shelvesOn(spotify).albumSongs("x"))
        assertEquals(0, spotify.apiRequests().size)
        now += SpotifyShelves.ALBUM_SONGS_MS
        shelvesOn(spotify).albumSongs("x")
        assertEquals(1, spotify.apiRequests().count { it.contains("/albums/x") })
    }

    @Test
    fun keptSongsThatCantBeReadAreAskedForAgain() = runBlocking {
        spotify.albums["x"] = FakeSpotify.album("x", tracks = 1) to listOf(FakeSpotify.albumTrack("t1", "One", 1))
        dao.saveAlbumSongs(SpotifyAlbumSongsEntity("x", "{not songs", now))
        assertEquals(listOf("One"), shelves.albumSongs("x").map { it.song.title })
        assertEquals(listOf("One"), KeptJson.decodeSongs(dao.albumSongs.getValue("x").songs)?.map { it.song.title })
    }

    @Test
    fun aSongsLinksAreKept() = runBlocking {
        assertNull(shelves.keptLinks("t1"))
        shelves.keepLinks("t1", "a1", listOf("r1" to "RM", "e1" to "eAeon"))
        shelves.keepLinks("t2", null, emptyList())
        assertEquals("a1" to listOf("r1" to "RM", "e1" to "eAeon"), shelvesOn(spotify).keptLinks("t1"))
        assertEquals(null to emptyList<Pair<String, String>>(), shelves.keptLinks("t2"))
    }

    @Test
    fun artistsFoundByNameAreRememberedAndAFollowedOneStaysFollowed() = runBlocking {
        spotify.followed += FakeSpotify.artist("f", "IVE")
        shelves.sync()
        spotify.foundArtists += FakeSpotify.artist("f", "IVE")
        spotify.foundArtists += FakeSpotify.artist("n", "Ive")
        assertEquals(listOf("f", "n"), shelves.artistsNamed("IVE").map { it.id })
        assertEquals(0, dao.artists.getValue("f").followedPosition)
        assertNull(dao.artists.getValue("n").followedPosition)
        assertEquals("https://i.scdn.co/n", dao.artists.getValue("n").imageUrl)
    }

    /** What clearing the kept data leaves of an artist. */
    private fun onlyTheName(id: String) = SpotifyArtistEntity(id, "Artist $id", null, emptyList(), null)

    private fun asked(id: String) = spotify.requests.count { it == "GET /v1/artists/$id" }

    @Test
    fun anArtistOfWhomOnlyTheNameIsLeftGetsTheirPictureBackWhenOpened() = runBlocking {
        dao.artists["a"] = onlyTheName("a")
        spotify.interruptsFor["/v1/artists/a"] = 500 to null
        // Without an answer the name does, and it's asked again.
        assertEquals("Artist a", shelves.artist("a").name)
        assertNull(dao.artists.getValue("a").imageUrl)
        spotify.interruptsFor.clear()
        assertEquals("https://i.scdn.co/a", shelves.artist("a").imageUrl)
        assertEquals(listOf("k-pop"), dao.artists.getValue("a").genres)
        val before = asked("a")
        shelves.artist("a")
        assertEquals(before, asked("a"))

        // Cleared again while the app runs: asked for again.
        dao.artists["a"] = onlyTheName("a")
        assertEquals("https://i.scdn.co/a", shelves.artist("a").imageUrl)
    }

    @Test
    fun anArtistWithoutMoreThanANameIsAskedForOnceWhileTheAppRuns() = runBlocking {
        dao.artists["a"] = onlyTheName("a")
        spotify.interruptsFor["/v1/artists/a"] = 404 to null
        repeat(3) { assertEquals("Artist a", shelves.artist("a").name) }
        assertEquals(1, asked("a"))
        // Followed ones come with the sync.
        dao.artists["f"] = onlyTheName("f").copy(followedPosition = 0)
        shelves.artist("f")
        assertEquals(0, asked("f"))
    }

    @Test
    fun aSearchFillsInAnArtistOfWhomOnlyTheNameIsLeft() = runBlocking {
        dao.artists["a"] = onlyTheName("a")
        dao.artists["b"] = onlyTheName("b")
        spotify.foundArtists += FakeSpotify.artist("a", "Artist a")
        assertEquals("https://i.scdn.co/a", shelves.artistsNamed("Artist a").single().imageUrl)
        assertEquals("https://i.scdn.co/a", dao.artists.getValue("a").imageUrl)
        shelves.remember(SpotifyArtist("b", "Artist b", "b.jpg", listOf("pop")))
        assertEquals("b.jpg", dao.artists.getValue("b").imageUrl)
        assertEquals(0, asked("a") + asked("b"))
    }

    @Test
    fun anArtistSearchedForTheirPictureIsNotTakenForTheSongsArtist() = runBlocking {
        spotify.foundArtists += FakeSpotify.artist("n", "Emp")
        spotify.foundArtists += FakeSpotify.artist("m", "EMP")
        shelves.pictureNamed("EMP")
        assertEquals(1, spotify.apiRequests().size)
        // Of two with the name it may be the other one: not for Go to Artist, nor for Follow.
        assertEquals(null, shelves.knownArtistNamed("EMP"))
        assertEquals(emptySet<String>(), dao.artists.keys)
    }

    @Test
    fun savingAnAlbumPutsItFirstOnTheShelfAndUnsavingTakesItOff() = runBlocking {
        spotify.savedAlbums += FakeSpotify.album("s1", "Saved Before")
        spotify.albums["x"] = FakeSpotify.album("x", "New One") to listOf(FakeSpotify.albumTrack("t1", "One", 1))
        shelves.sync()
        shelves.albumSongs("x")

        shelves.setSaved("x", saved = true)
        assertEquals("PUT /v1/me/library", spotify.requests.last())
        assertEquals(listOf("x", "s1"), spotify.savedAlbums.map { it.getString("id") })
        assertEquals(listOf("x", "s1"), dao.saved().map { it.id })

        shelves.setSaved("x", saved = false)
        assertEquals("DELETE /v1/me/library", spotify.requests.last())
        assertEquals(listOf("s1"), dao.saved().map { it.id })
        // Changed here: the page doesn't ask Spotify whether it's saved.
        spotify.requests.clear()
        shelves.checkSaved("x")
        assertEquals(0, spotify.apiRequests().size)
    }

    @Test
    fun followingAndUnfollowingAnArtist() = runBlocking {
        spotify.followed += FakeSpotify.artist("f", "IVE")
        shelves.sync()
        shelves.artist("n")

        shelves.setFollowed("n", followed = true)
        assertEquals(listOf("n", "f"), spotify.followed.map { it.getString("id") })
        assertEquals(
            listOf("n", "f"),
            dao.artists.values.filter { it.followedPosition != null }
                .sortedBy { it.followedPosition }.map { it.id }
        )

        shelves.setFollowed("f", followed = false)
        assertNull(dao.artists.getValue("f").followedPosition)
        assertEquals(listOf("n"), spotify.followed.map { it.getString("id") })
    }

    @Test
    fun aRefusedChangeChangesNothingHere() = runBlocking {
        spotify.albums["x"] = FakeSpotify.album("x") to emptyList()
        shelves.albumSongs("x")
        spotify.refusingLibrary += "spotify:album:x"
        val e = assertThrows(SpotifyException.Status::class.java) { runBlocking { shelves.setSaved("x", true) } }
        assertEquals(403, e.status)
        assertNull(dao.albums.getValue("x").savedPosition)
    }

    @Test
    fun whatTheSpotifyAppChangedIsAskedOnceWhileTheAppRuns() = runBlocking {
        spotify.albums["x"] = FakeSpotify.album("x") to emptyList()
        shelves.albumSongs("x")
        shelves.artist("a")
        // Saved and followed in the Spotify app after the last sync.
        spotify.savedAlbums += FakeSpotify.album("x")
        spotify.followed += FakeSpotify.artist("a", "Artist a")

        shelves.checkSaved("x")
        shelves.checkFollowed("a")
        assertNotNull(dao.albums.getValue("x").savedPosition)
        assertNotNull(dao.artists.getValue("a").followedPosition)
        assertEquals(2, spotify.requests.count { it.startsWith("GET /v1/me/library/contains") })

        spotify.savedAlbums.clear()
        shelves.checkSaved("x")
        assertEquals(2, spotify.requests.count { it.startsWith("GET /v1/me/library/contains") })
    }

    @Test
    fun anArtistPageAsksForTheArtistOnceThoughItsReleasesAndItsCheckAskTogether() = runBlocking {
        spotify.releases["r"] = listOf(FakeSpotify.album("r1"))
        // As SpotifyArtistViewModel does when the page opens: both want the unknown artist.
        coroutineScope {
            launch { shelves.releases("r") }
            launch { shelves.artist("r") }
        }
        assertEquals(1, spotify.requests.count { it == "GET /v1/artists/r" })
    }

    /** The album's row was read before Spotify was asked and written back after: the save was lost. */
    @Test
    fun anAlbumSavedWhileItsSongsAreReadStaysSaved() = runBlocking {
        val fake = FakeSpotify(parallel = true)
        try {
            val shelves = shelvesOn(fake)
            fake.albums["x"] = FakeSpotify.album("x") to emptyList()
            shelves.albumSongs("x")
            // Its songs aren't kept any more, the album is: the page shows with Save.
            dao.albumSongs.clear()
            shelves.forgetKept()
            val asked = CountDownLatch(1)
            val saved = CountDownLatch(1)
            fake.hold = {
                if (it == "GET /v1/albums/x") {
                    asked.countDown()
                    saved.await(5, TimeUnit.SECONDS)
                }
            }
            val page = launch(Dispatchers.IO) { shelves.albumSongs("x") }
            assertTrue(withContext(Dispatchers.IO) { asked.await(5, TimeUnit.SECONDS) })
            shelves.setSaved("x", saved = true)
            saved.countDown()
            page.join()
            assertNotNull(dao.albums.getValue("x").savedPosition)
        } finally {
            fake.close()
        }
    }

    @Test
    fun aCheckAnsweredBeforeASaveHereDoesntUndoTheSave() = runBlocking {
        val fake = FakeSpotify(parallel = true)
        try {
            val shelves = shelvesOn(fake)
            fake.albums["x"] = FakeSpotify.album("x") to emptyList()
            shelves.albumSongs("x")
            // The page's check: Spotify answers "not saved"; the answer arrives after the tap.
            val asked = CountDownLatch(1)
            val saved = CountDownLatch(1)
            fake.hold = {
                if (it == "GET /v1/me/library/contains") {
                    asked.countDown()
                    saved.await(5, TimeUnit.SECONDS)
                }
            }
            val check = launch(Dispatchers.IO) { shelves.checkSaved("x") }
            withContext(Dispatchers.IO) { asked.await(5, TimeUnit.SECONDS) }
            shelves.setSaved("x", saved = true)
            saved.countDown()
            check.join()
            assertNotNull(dao.albums.getValue("x").savedPosition)
        } finally {
            fake.close()
        }
    }

    @Test
    fun aSaveIsKeptHereThoughThePageClosesWhileItIsSent() = runBlocking {
        spotify.albums["x"] = FakeSpotify.album("x") to emptyList()
        shelves.albumSongs("x")
        val sent = CountDownLatch(1)
        val answer = CountDownLatch(1)
        spotify.hold = {
            if (it == "PUT /v1/me/library") {
                sent.countDown()
                answer.await(5, TimeUnit.SECONDS)
            }
        }
        val page = launch { shelves.setSaved("x", saved = true) }
        withContext(Dispatchers.IO) { sent.await(5, TimeUnit.SECONDS) }
        // Back pressed: the page's scope ends while Spotify is saving it.
        page.cancel()
        answer.countDown()
        page.join()
        assertEquals(listOf("x"), spotify.savedAlbums.map { it.getString("id") })
        assertNotNull(dao.albums.getValue("x").savedPosition)
    }

    @Test
    fun aRefusedCheckIsNotAskedAgainButAnUnreadableAnswerIsNoCrash() = runBlocking {
        shelves.artist("a")
        // A login without the permission: Spotify refuses, and would refuse again.
        spotify.interruptsFor["/v1/me/library/contains"] = 403 to null
        shelves.checkFollowed("a")
        shelves.checkFollowed("a")
        assertEquals(1, spotify.requests.count { it.startsWith("GET /v1/me/library/contains") })

        // A captive portal's page instead of Spotify's answer: nothing changes, nothing throws.
        spotify.interruptsFor.clear()
        spotify.albums["x"] = FakeSpotify.album("x") to emptyList()
        shelves.albumSongs("x")
        spotify.containsBody = "<html>Sign in to the Wi-Fi</html>"
        shelves.checkSaved("x")
        assertNull(dao.albums.getValue("x").savedPosition)
        // Not taken as an answer: asked again next time.
        spotify.containsBody = null
        spotify.savedAlbums += FakeSpotify.album("x")
        shelves.checkSaved("x")
        assertNotNull(dao.albums.getValue("x").savedPosition)
    }

    @Test
    fun songsWithoutTheirAlbumAreReadAgain() = runBlocking {
        spotify.albums["x"] = FakeSpotify.album("x", tracks = 1) to listOf(FakeSpotify.albumTrack("t1", "One", 1))
        shelves.albumSongs("x")
        dao.albums.remove("x")
        assertEquals(listOf("One"), shelves.albumSongs("x").map { it.song.title })
        assertTrue("x" in dao.albums)
    }
}
