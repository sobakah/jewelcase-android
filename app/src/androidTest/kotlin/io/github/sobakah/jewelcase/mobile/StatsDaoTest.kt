package io.github.sobakah.jewelcase.mobile

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.core.listeningSummary
import io.github.sobakah.jewelcase.mobile.library.RoomPlayPictureStore
import io.github.sobakah.jewelcase.mobile.library.db.AlbumPicture
import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlayArtistFoundEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaySongFoundEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyVersionEntity
import io.github.sobakah.jewelcase.mobile.library.db.libraryTrack
import io.github.sobakah.jewelcase.mobile.playback.Extras
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import io.github.sobakah.jewelcase.mobile.playback.PlayLog
import io.github.sobakah.jewelcase.mobile.ui.stats.playEntry
import io.github.sobakah.jewelcase.mobile.ui.stats.songsCreditedTo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The play log's queries on a real (in-memory) SQLite (CONCEPT.md §6.3). */
@RunWith(AndroidJUnit4::class)
class StatsDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()
    private val stats = db.statsDao()

    @After
    fun close() = db.close()

    private fun play(at: Long, title: String) = PlayLogEntity(
        played = at, msPlayed = 30_000, durationMs = 180_000, trackId = null, spotifyUri = "spotify:track:$title",
        title = title, artist = "A", album = null, albumArtist = null, genre = null, imageUrl = null
    )

    @Test
    fun playsByPeriodOldestFirstAndDeleted() = runBlocking {
        assertNull(stats.firstPlay())
        stats.log(play(300, "c"))
        stats.log(play(100, "a"))
        stats.log(play(200, "b"))
        assertEquals(100L, stats.firstPlay())
        // From inclusive, to exclusive.
        assertEquals(listOf("a", "b"), stats.plays(100, 300).map { it.title })
        assertEquals(3, stats.count().first())
        stats.deleteAll()
        assertEquals(0, stats.count().first())
    }

    private fun track(path: String, album: String, title: String? = "Hello", coverKey: String? = "e:$path") =
        libraryTrack(0, path, title)
            .copy(
                documentUri = "doc:$path",
                coverKey = coverKey,
                artist = "Adele",
                album = album,
                albumArtist = "Adele"
            )

    private fun libraryPlay(at: Long, trackId: Long?, title: String, album: String) = PlayLogEntity(
        played = at, msPlayed = 30_000, durationMs = 180_000, trackId = trackId, spotifyUri = null,
        title = title, artist = "Adele", album = album, albumArtist = "Adele", genre = null, imageUrl = null
    )

    /** A song whose file went and came back got a new ID: its plays had no cover and didn't play. */
    @Test
    fun playsFollowASongThatWasScannedInAgain() = runBlocking {
        val files = listOf(track("a/25/1.flac", "25"), track("a/30/1.flac", "30"), track("a/30/2.flac", "30", null))
        db.dao().upsertTracks(files)
        suspend fun id(path: String) = db.dao().trackByPath(path)!!.id
        val old = files.map { id(it.relativePath) }
        stats.log(libraryPlay(1, old[0], "Hello", "25"))
        stats.log(libraryPlay(2, old[1], "Hello", "30"))
        stats.log(libraryPlay(3, old[2], "2.flac", "30"))
        // Another device's, read before its file was here; and a Spotify song of the same name.
        stats.log(libraryPlay(4, null, "hello", "30"))
        stats.log(play(5, "Hello").copy(artist = "Adele"))
        assertEquals("only the other device's is without its song", 1, stats.relinkPlays())

        db.dao().deleteTracks(old)
        db.dao().upsertTracks(files)
        assertNotEquals(old[0], id("a/25/1.flac"))
        assertEquals(4, stats.relinkPlays())
        val expected = listOf("a/25/1.flac", "a/30/1.flac", "a/30/2.flac", "a/30/1.flac").map { id(it) }
        assertEquals(expected + null, stats.plays(0, 10).map { it.trackId })
        assertEquals(0, stats.relinkPlays())
    }

    /** Several known artists of a name have no picture to show: they were searched at every start. */
    @Test
    fun whatSpotifyWasAskedIsKeptAlsoWithoutAnAnswer() = runBlocking {
        var now = 100L * RoomPlayPictureStore.MISS_KEPT_MS
        val store = RoomPlayPictureStore(stats, db.shelfDao()) { now }
        db.shelfDao().upsertArtists(
            listOf("1", "2").map { SpotifyArtistEntity(it, "Emp", "u$it", emptyList(), null) } +
                SpotifyArtistEntity("3", "Arca", "u3", emptyList(), null)
        )
        stats.log(play(1, "a").copy(remoteId = "desk:1"))
        assertEquals("known", false, store.withoutPicture("arca"))
        assertEquals(true, store.withoutPicture("Emp"))
        assertEquals(listOf("spotify:track:a"), store.withoutImage(listOf("spotify:track:a")))
        store.setArtist("Emp", "u")
        store.setArtist("Nobody", null)
        store.setSong("spotify:track:a", null, 0)
        assertEquals("u", stats.artistFound("EMP")?.imageUrl)
        assertEquals(listOf(false, false), listOf("emp", "Nobody").map { store.withoutPicture(it) })
        assertEquals(emptyList<String>(), store.withoutImage(listOf("spotify:track:a")))

        now += RoomPlayPictureStore.MISS_KEPT_MS + 1
        assertEquals("only misses again", listOf(false, true), listOf("Emp", "Nobody").map { store.withoutPicture(it) })
        assertEquals(listOf("spotify:track:a"), store.withoutImage(listOf("spotify:track:a")))
    }

    /** The sync files have no images: other devices' plays of Spotify songs showed none. */
    @Test
    fun imagesFromWhateverThePhoneKeeps() = runBlocking {
        stats.log(play(1, "a").copy(remoteId = "desk:1"))
        stats.log(play(2, "a").copy(remoteId = "desk:2"))
        stats.log(play(3, "b").copy(remoteId = "desk:3", durationMs = 0))
        val playlists = db.localPlaylistDao()
        val playlist = playlists.insert(LocalPlaylistEntity(name = "P", created = 1, modified = 1))
        playlists.insertItems(
            listOf(
                LocalPlaylistItemEntity(
                    playlistId = playlist, position = 0, trackId = null, spotifyUri = "spotify:track:a", title = "a",
                    artists = listOf("Björk", "Arca"), album = "Vulnicura", durationMs = 1, imageUrl = "u1", added = 1
                )
            )
        )
        stats.fillKnownImages()
        assertEquals(listOf("u1", "u1", null), stats.plays(0, 10).map { it.imageUrl })
        stats.saveFound(PlaySongFoundEntity("spotify:track:b", "u2", 200_000, keptAt = 5))
        assertEquals("u2" to 200_000L, stats.plays(3, 4).single().let { it.imageUrl to it.durationMs })
        assertEquals(200_000L, stats.spotifyLength("spotify:track:b"))
        // Spotify's data goes after a while, the plays stay.
        db.keptDao().clearSpotify(6)
        assertEquals(null to 0L, stats.plays(3, 4).single().let { it.imageUrl to it.durationMs })

        assertEquals(AlbumPicture(null, "u1", null), stats.albumPicture("vulnicura", "Björk"))
        assertNull("another artist's album of that name", stats.albumPicture("Vulnicura", "Bj"))
        assertNull(stats.albumPicture("Vulnicura", null))
        // The library's own cover comes first.
        db.dao().upsertTracks(listOf(track("b/1.flac", "Vulnicura").copy(albumArtist = "Björk")))
        assertEquals("e:b/1.flac", stats.albumPicture("Vulnicura", "Björk")?.coverKey)
    }

    /**
     * Names whose accented capitals differ ("BJÖRK", "Björk") found no picture, artist page or
     * Follow: `COLLATE NOCASE` ignores case only for A to Z.
     */
    @Test
    fun namesMatchWhateverTheirLettersCase() = runBlocking {
        val playlists = db.localPlaylistDao()
        val playlist = playlists.insert(LocalPlaylistEntity(name = "P", created = 1, modified = 1))
        playlists.insertItems(
            listOf(
                LocalPlaylistItemEntity(
                    playlistId = playlist, position = 0, trackId = null, spotifyUri = "spotify:track:a", title = "a",
                    artists = listOf("Björk"), album = "Élan", durationMs = 1, imageUrl = "u1", added = 1
                )
            )
        )
        assertEquals(AlbumPicture(null, "u1", null), stats.albumPicture("ÉLAN", "BJÖRK"))
        db.dao().upsertTracks(listOf(track("b/1.flac", "Élan").copy(albumArtist = "Björk")))
        assertEquals("e:b/1.flac", stats.albumPicture("ÉLAN", "BJÖRK")?.coverKey)

        val shelf = db.shelfDao()
        shelf.upsertArtists(listOf(SpotifyArtistEntity("b", "Björk", "img", emptyList(), followedPosition = 0)))
        assertEquals("b", shelf.knownNamed("BJÖRK").first()?.id)
        assertEquals("b", shelf.followedNamed("BJÖRK").first()?.id)
        assertEquals(true, db.dao().hasSpotifyPicture("BJÖRK"))
        db.dao().insertArtists(listOf(ArtistEntity("name:björk", "Björk", "Björk")))
        assertEquals("name:björk", db.dao().artistKeyNamed("BJÖRK"))

        stats.saveFound(PlayArtistFoundEntity("Ólafur Arnalds", "u2", 1))
        assertEquals("u2", stats.artistFound("ÓLAFUR ARNALDS")?.imageUrl)

        stats.log(play(1, "s").copy(artist = "Björk"))
        assertEquals(listOf("spotify:track:s"), stats.artistMostPlayed(null, "BJÖRK", 5).first().map { it.spotifyUri })
    }

    /** Names with commas, which nothing here knows. */
    @Test
    fun aSpotifySongsPlayCountsForEachOfItsArtists() = runBlocking {
        val log =
            PlayLog(CoroutineScope(Dispatchers.Unconfined), { true }, { null }, { stats.log(it) }, clock = { 5_000 })
        for (artists in listOf(listOf("Tyler, The Creator", "Kali Uchis"), listOf("Earth, Wind & Fire"))) {
            val extras = Bundle().apply { putStringArrayList(Extras.ARTISTS, ArrayList(artists)) }
            val metadata = MediaMetadata.Builder().setTitle("T").setArtist(artists.joinToString(", "))
                .setDurationMs(60_000).setExtras(extras).build()
            val id = MediaIds.stream("spotify:track:${artists.size}", null)
            log.left(MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build(), 40_000)
        }
        stats.count().first { it == 2 }
        val plays = stats.plays(0, 10)
        assertEquals(
            setOf("Tyler, The Creator", "Kali Uchis", "Earth, Wind & Fire"),
            listeningSummary(plays.map(::playEntry), emptyList(), stats.artistNames()).artists.map { it.name }.toSet()
        )
        assertEquals(listOf("spotify:track:2"), songsCreditedTo("Tyler, The Creator", plays))
    }

    /** Only the first of a file's artists was read up to 1.5.1: its plays were another song's then. */
    @Test
    fun aFilesArtistsReachItsEarlierPlays() = runBlocking {
        db.dao().upsertTracks(
            listOf(
                track("a.flac", "B").copy(artist = "A, B", artists = listOf("A", "B")),
                track("b.flac", "B").copy(artist = "A, B")
            )
        )
        val (listed, joined) = stats.librarySongs().sortedBy { it.relativePath }.map { it.id }
        fun played(at: Long, id: Long, artist: String) =
            play(at, "T").copy(trackId = id, spotifyUri = null, artist = artist)
        stats.log(played(1, listed, "A"))
        stats.log(played(2, listed, "Someone else"))
        stats.log(played(3, joined, "A"))
        assertEquals(1, stats.takeFilesArtists())
        assertEquals(0, stats.takeFilesArtists())
        assertEquals(listOf("A, B", "Someone else", "A"), stats.plays(0, 10).map { it.artist })
        assertEquals(listOf("A", "B"), stats.plays(0, 2).first().artists)
    }

    /** One name with a comma by itself may be several, joined by Jewelcase. */
    @Test
    fun namesListedForPlaysStayWhole() = runBlocking {
        stats.log(play(1, "a").copy(artists = listOf("Tyler, The Creator", "RM")))
        stats.log(play(2, "b").copy(artists = listOf("Hall & Oates")))
        stats.log(play(3, "c").copy(artists = listOf("RM, eAeon")))
        assertEquals(listOf("Hall & Oates", "RM", "Tyler, The Creator"), stats.artistNames().sorted())
    }

    /** A song added here may have Jewelcase's joined names until Spotify has it. */
    @Test
    fun aPlaylistWithChangesWaitingCorrectsNoPlays() = runBlocking {
        stats.log(play(1, "a").copy(artist = "RM, eAeon", artists = listOf("RM", "eAeon")))
        val sql = db.openHelper.writableDatabase
        sql.execSQL(
            "INSERT INTO playlist_item (playlistId, position, uri, title, artists, durationMs, isLocal, isPlayable) " +
                "VALUES ('p', 0, 'spotify:track:a', 'a', 'RM, eAeon', 1, 0, 1)"
        )
        sql.execSQL("INSERT INTO spotify_outbox (playlistId, op, created) VALUES ('p', '{}', 1)")
        stats.takeSpotifysLists()
        assertEquals(listOf("RM", "eAeon"), stats.plays(0, 10).single().artists)
    }

    /** Plays and playlists from a Jewelcase that only has joined names take Spotify's list, if it's the same artists. */
    @Test
    fun joinedArtistsBecomeSpotifysList() = runBlocking {
        val duet = listOf("Kali Uchis", "Tyler, The Creator")
        val joined = duet.joinToString(", ")
        stats.log(play(1, "duet").copy(artist = joined, artists = listOf("Kali Uchis", "Tyler", "The Creator")))
        stats.log(play(2, "duet").copy(artist = "Someone else", artists = listOf("Someone else")))
        stats.log(play(3, "other").copy(artist = joined, artists = listOf(joined)))
        val playlists = db.localPlaylistDao()
        val playlist = playlists.insert(LocalPlaylistEntity(name = "P", created = 1, modified = 1))
        playlists.insertItems(
            listOf(
                LocalPlaylistItemEntity(
                    playlistId = playlist, position = 0, trackId = null, spotifyUri = "spotify:track:duet",
                    title = "duet", artists = listOf(joined),
                    album = null,
                    durationMs = 1,
                    imageUrl = null,
                    added = 1
                )
            )
        )
        stats.takeSpotifysLists()
        assertEquals(listOf(joined), playlists.itemsNow(playlist).single().artists)

        db.spotifyDao().saveVersion(
            SpotifyVersionEntity(1, "spotify:track:duet", true, "duet", duet, null, 1, null, 1)
        )
        stats.takeSpotifysLists()
        assertEquals(listOf(duet, listOf("Someone else"), listOf(joined)), stats.plays(0, 10).map { it.artists })
        assertEquals(duet, playlists.itemsNow(playlist).single().artists)

        // A song asked Spotify for its picture brings them too.
        RoomPlayPictureStore(stats, db.shelfDao()) { 1 }.setSong("spotify:track:other", "u", 1, duet)
        assertEquals(duet, stats.plays(3, 4).single().artists)
    }

    /** A file's credit is split without Spotify's names, which may go at any time. */
    @Test
    fun onlyTheLibrarysArtistsStayWhole() = runBlocking {
        db.shelfDao().upsertArtists(listOf(SpotifyArtistEntity("t", "Tyler, The Creator", null, emptyList(), 0)))
        db.dao().insertArtists(listOf(ArtistEntity("name:ewf", "Earth, Wind & Fire", "Earth, Wind & Fire")))
        assertEquals(listOf("Earth, Wind & Fire"), stats.artistNames())
        assertEquals(listOf("Earth, Wind & Fire", "Tyler, The Creator"), stats.namesForSplitting().sorted())
    }
}
