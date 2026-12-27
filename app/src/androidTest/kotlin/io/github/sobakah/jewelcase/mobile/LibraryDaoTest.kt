package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.AudioDocument
import io.github.sobakah.jewelcase.mobile.library.DocumentSource
import io.github.sobakah.jewelcase.mobile.library.Listing
import io.github.sobakah.jewelcase.mobile.library.RoomLibraryStore
import io.github.sobakah.jewelcase.mobile.library.Scanner
import io.github.sobakah.jewelcase.mobile.library.db.AlbumArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.QueueEntryEntity
import io.github.sobakah.jewelcase.mobile.library.db.QueueStateEntity
import io.github.sobakah.jewelcase.mobile.library.db.RecentlyPlayedEntity
import io.github.sobakah.jewelcase.mobile.library.db.libraryTrack
import io.github.sobakah.jewelcase.mobile.playback.goesOn
import io.github.sobakah.jewelcase.mobile.playback.keptQueue
import io.github.sobakah.jewelcase.mobile.playback.recentlyPlayedSongs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private fun track(id: Long, title: String, artists: List<String> = emptyList()) = libraryTrack(id, title = title)
        .copy(albumArtists = artists, genres = listOf("K-Pop", "Pop"), gainTrackDb = -7.0)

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

    /** Artist pages' *Your Most Played*: their library songs and Spotify songs by name, most played first. */
    @Test
    fun anArtistsSongsPlayedMost() = runBlocking {
        val stats = db.statsDao()
        dao.upsertTracks(listOf(track(1, "own"), track(2, "joint"), track(3, "guest"), track(4, "other")))
        dao.replaceLibrary(
            listOf(album("one", artist = "TXT"), album("two", artist = "Other")),
            listOf(
                AlbumTrackEntity("one", 0, 1, 1),
                AlbumTrackEntity("one", 1, 2, 1),
                AlbumTrackEntity("two", 0, 3, 1),
                AlbumTrackEntity("two", 1, 4, 1)
            ),
            listOf(AlbumArtistEntity("one", 0, "TXT"), AlbumArtistEntity("two", 0, "Other")),
            listOf(ArtistEntity("name:txt", "TXT", "txt"), ArtistEntity("name:other", "Other", "other")),
            listOf(
                ArtistAlbumEntity("name:txt", "one", "credit", 0),
                ArtistAlbumEntity("name:other", "two", "credit", 0)
            ),
            listOf(ArtistTrackEntity("name:txt", 3))
        )
        fun play(at: Long, trackId: Long?, uri: String? = null, artist: String? = "TXT", title: String = "s") =
            PlayLogEntity(
                played = at, msPlayed = 30_000, durationMs = 2000, trackId = trackId, spotifyUri = uri,
                title = title, artist = artist, album = null, albumArtist = artist?.substringBefore(", "),
                genre = null, imageUrl = null
            )
        stats.log(play(1, 1))
        stats.log(play(2, 3))
        stats.log(play(3, 3))
        stats.log(play(4, 4, artist = "Other"))
        // Spotify songs by the name, also as the first of several artists; a gone file isn't shown.
        stats.log(play(5, null, "spotify:track:a", artist = "txt, Someone", title = "streamed"))
        stats.log(play(6, null, "spotify:track:a", artist = "txt, Someone", title = "streamed"))
        stats.log(play(7, null, "spotify:track:a", artist = "txt, Someone", title = "streamed"))
        stats.log(play(8, null, "spotify:track:b", artist = "Someone Else"))
        stats.log(play(9, 99))

        val played = stats.artistMostPlayed("name:txt", "TXT", 5).first()
        assertEquals(listOf("streamed", "guest", "own"), played.map { it.title })
        assertEquals(listOf(3, 2, 1), played.map { it.plays })
        assertEquals(listOf(null, 3L, 1L), played.map { it.trackId })
        // A Spotify artist's page: their Spotify songs only.
        assertEquals(listOf("spotify:track:a"), stats.artistMostPlayed(null, "TXT", 5).first().map { it.spotifyUri })
        assertEquals(1, stats.artistMostPlayed("name:txt", "TXT", 1).first().size)
    }

    @Test
    fun searchingIgnoresCaseInEveryAlphabetAndTakesSignsAsTheyAre() = runBlocking {
        dao.upsertTracks(listOf(track(1, "ÄRGER"), track(2, "100% Love"), track(3, "snake_case"), track(4, "Plain")))
        assertEquals(listOf("ÄRGER"), dao.searchTracks("ärger").first().map { it.title })
        assertEquals(listOf("100% Love"), dao.searchTracks("%").first().map { it.title })
        assertEquals(listOf("snake_case"), db.spotifyDao().searchSongs("_").first().map { it.title })
    }

    @Test
    fun aSongIsFoundByItsNameInAnyCase() = runBlocking {
        dao.upsertTracks(listOf(track(1, "ÉTÉ")))
        assertEquals(listOf(1L), dao.tracksNamed("été", "a").map { it.id })
    }

    @Test
    fun aScanThatFailsWhileGroupingStoresNothing() = runBlocking {
        val store = RoomLibraryStore(db)
        dao.upsertTracks(listOf(track(1, "stays")))
        val empty = object : DocumentSource {
            override fun walk() = Listing(emptyList(), emptyList())

            override fun readTags(document: AudioDocument) = error("nothing to read")
        }
        val failed = runCatching { Scanner(store, group = { error("no albums") }).scan(empty) }
        assertEquals("no albums", failed.exceptionOrNull()?.message)
        // The song that went is still there, so the next scan finds the change again.
        assertEquals(listOf(1L), dao.allTracks().map { it.id })
    }

    /** The queue as it was, for the next start: a second one replaces it whole. */
    @Test
    fun theQueueIsKeptInOrder() = runBlocking {
        fun entry(position: Int, track: Long?, uri: String?) = QueueEntryEntity(
            position,
            if (uri == null) "local" else "spotify",
            track,
            uri,
            "album:x",
            artists = if (uri == null) emptyList() else listOf("A", "B"),
            nextUp = position == 1,
            place = 5 - position
        )
        dao.replaceQueue(listOf(entry(0, 7, null), entry(1, 8, null), entry(2, 9, null)))
        val songs = listOf(entry(1, null, "spotify:track:s"), entry(0, 7, null))
        dao.replaceQueue(songs)
        assertEquals(songs.reversed(), dao.queueEntries())
        assertNull(dao.queueState())
        dao.saveQueueState(QueueStateEntity(currentIndex = 1, positionMs = 5, shuffle = true, repeatMode = 2))
        val state = QueueStateEntity(currentIndex = 0, positionMs = 9, shuffle = false, repeatMode = 0)
        dao.saveQueueState(state)
        assertEquals(state, dao.queueState())
    }

    /** What headphones' play button goes on with: nothing without a song, a Spotify song only when Spotify can play. */
    @Test
    fun thePlayButtonGoesOnOnlyWithASongThatPlays() = runBlocking {
        assertFalse(dao.keptQueue().goesOn(spotifyReady = true))
        // The file is gone.
        dao.replaceQueue(listOf(QueueEntryEntity(0, "local", 7, null, null)))
        assertFalse(dao.keptQueue().goesOn(spotifyReady = true))

        val streamed =
            QueueEntryEntity(1, "spotify", null, "spotify:track:s", null, title = "S", nextUp = true, place = 0)
        dao.replaceQueue(listOf(QueueEntryEntity(0, "local", 7, null, null), streamed))
        dao.saveQueueState(QueueStateEntity(currentIndex = 1, positionMs = 5_000, shuffle = true, repeatMode = 2))
        val kept = dao.keptQueue()
        assertEquals(listOf(true to 0), kept.items.map { it.user to it.place })
        assertEquals(listOf(0, 5_000L, true, 2), listOf(kept.index, kept.positionMs, kept.shuffle, kept.repeatMode))
        assertTrue(kept.goesOn(spotifyReady = true))
        assertFalse(kept.goesOn(spotifyReady = false))
    }

    @Test
    fun recentlyPlayedHasTheNewestThirtySongsWhoseFilesAreThere() = runBlocking {
        dao.upsertTracks(listOf(track(1, "here"), track(2, "gone later")))
        dao.addRecentlyPlayed(RecentlyPlayedEntity(localTrackId = 1))
        repeat(28) {
            val uri = "spotify:track:$it"
            dao.addRecentlyPlayed(
                RecentlyPlayedEntity(
                    localTrackId = null,
                    spotifyUri = uri,
                    title = "S$it",
                    artists = listOf("A, B", "C")
                )
            )
        }
        dao.addRecentlyPlayed(RecentlyPlayedEntity(localTrackId = 2))
        dao.addRecentlyPlayed(RecentlyPlayedEntity(localTrackId = 1))
        val songs = dao.recentlyPlayedSongs().first()
        assertEquals(30, songs.size)
        assertEquals(listOf("S0", "gone later", "here"), listOf(songs.first(), songs[28], songs[29]).map { it.title })
        assertEquals(listOf("A, B", "C"), songs.first().artists)

        dao.deleteTracks(listOf(2))
        assertEquals(29, dao.recentlyPlayedSongs().first().size)
        dao.clearRecentlyPlayed()
        assertTrue(dao.recentlyPlayedSongs().first().isEmpty())
    }
}
