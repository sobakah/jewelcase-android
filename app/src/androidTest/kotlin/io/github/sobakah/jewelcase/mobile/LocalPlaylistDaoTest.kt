package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.LocalPlaylists
import io.github.sobakah.jewelcase.mobile.library.PlaylistFiles
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Playlists kept on the phone, on a real (in-memory) SQLite. */
@RunWith(AndroidJUnit4::class)
class LocalPlaylistDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()
    private var now = 1_000L
    private val playlists = LocalPlaylists(db.localPlaylistDao(), db.dao()) { now++ }
    private val dao = db.localPlaylistDao()

    @After
    fun close() = db.close()

    private fun stream(id: String) =
        QueueSong.Stream("spotify:track:$id", "Song $id", listOf("A", "B"), "Album", 60_000, null)

    private fun file(id: Long, path: String, title: String, artist: String, durationMs: Long) = TrackEntity(
        id = id, relativePath = path, documentUri = "doc:$id", lastModified = 1, size = 1, added = 1, coverKey = null,
        title = title, artist = artist, album = "Al", albumArtist = artist, albumArtists = emptyList(),
        albumArtistSort = null, disc = 1, number = 1, year = null, genres = emptyList(), mbAlbumId = null,
        mbReleaseGroupId = null, mbAlbumArtistIds = emptyList(), releaseComment = null, releaseType = null,
        compilation = false, isrc = null, barcode = null, gainTrackDb = null, gainAlbumDb = null, peakTrack = null,
        peakAlbum = null, hasLyrics = false, lyricsSynced = false, hasCover = false, durationMs = durationMs,
        format = "FLAC", bitrate = null, sampleRate = null, bitDepth = null, channels = null
    )

    @Test
    fun anImportFindsFilesByPathThenByTagsAndKeepsTheRest() = runBlocking {
        db.dao().upsertTracks(
            listOf(
                file(1, "RM/Indigo/01 Yun.flac", "Yun", "RM", 200_000),
                file(2, "Indigo/01 Yun.flac", "Yun", "Someone", 100_000),
                file(3, "TXT/Album/02 Song.m4a", "Song", "TXT", 180_000)
            )
        )
        val (id, matched) = playlists.import(
            " Road Trip ",
            listOf(
                PlaylistFiles.Entry("/home/x/Musik/RM/Indigo/01 Yun.flac"),
                // No such path, but one file of that title, artist and length.
                PlaylistFiles.Entry("/elsewhere/song.m4a", "song", "txt", durationMs = 181_000),
                PlaylistFiles.Entry(null, "Streamed", "S", durationMs = 1_000, spotifyUri = "spotify:track:s"),
                PlaylistFiles.Entry("/gone/x.flac", "Gone", "G")
            )
        )
        assertEquals(2, matched)
        assertEquals("Road Trip", dao.playlistNow(id)?.name)
        val songs = dao.songs(id).first()
        assertEquals(listOf(1L, 3L, null, null), songs.map { it.trackId })
        assertEquals(listOf(null, null, "spotify:track:s", null), songs.map { it.spotifyUri })
        assertEquals("Gone", songs[3].title)
    }

    /** Add to Playlist… on a playlist that has the song: Remove takes out every copy, only there. */
    @Test
    fun songsAlreadyInAPlaylistAreTakenOut() = runBlocking {
        db.dao().upsertTracks(listOf(file(1, "A/one.flac", "One", "A", 1_000)))
        val mine = playlists.create("Mine", listOf(stream("a"), stream("b"), QueueSong.Library(1), stream("a")))
        val other = playlists.create("Other", listOf(stream("a")))
        assertEquals(true, playlists.remove(mine, listOf(stream("a"), QueueSong.Library(1))))
        val songs = dao.songs(mine).first()
        assertEquals(listOf("Song b"), songs.map { it.title })
        assertEquals(listOf(0), songs.map { it.position })
        assertEquals(false, playlists.remove(mine, listOf(stream("a"))))
        assertEquals(listOf("Song a"), dao.songs(other).first().map { it.title })
    }

    @Test
    fun songsInOrderMovedRemovedAndGoneWithThePlaylist() = runBlocking {
        val mine = playlists.create("Mine", listOf(stream("a"), stream("b")))
        val other = playlists.create("Other")
        playlists.add(mine, listOf(stream("c")))
        // A library song that isn't in the library: left out.
        playlists.add(mine, listOf(QueueSong.Library(999)))
        val songs = dao.songs(mine).first()
        assertEquals(listOf("Song a", "Song b", "Song c"), songs.map { it.title })
        assertEquals(listOf(0, 1, 2), songs.map { it.position })
        assertEquals(listOf("A", "B"), songs[0].artists)

        // The latest changed first; with their songs and length.
        playlists.add(other, listOf(stream("a")))
        val rows = dao.playlists().first()
        assertEquals(listOf("Other", "Mine"), rows.map { it.name })
        assertEquals(3, rows.single { it.id == mine }.songs)
        assertEquals(180_000L, rows.single { it.id == mine }.durationMs)

        // Which playlists hold any of these songs.
        val holding = dao.holding(emptyList(), listOf("spotify:track:a", "spotify:track:c"))
            .associate { it.playlistId to it.songs }
        assertEquals(mapOf(mine to 2, other to 1), holding)
        // Details: the names of those that have a song, and what is kept of a Spotify song.
        assertEquals(listOf("Mine", "Other"), dao.namesHolding(emptyList(), listOf("spotify:track:a")))
        assertEquals(listOf("Mine"), dao.namesHolding(emptyList(), listOf("spotify:track:c")))
        assertEquals(emptyList<String>(), dao.namesHolding(listOf(999), listOf("spotify:track:none")))
        assertEquals("Song c", dao.itemWithUri("spotify:track:c")?.title)
        assertEquals(null, dao.itemWithUri("spotify:track:none"))

        // c to the top, b out: renumbered.
        val ids = songs.map { it.id }
        playlists.reorder(mine, listOf(ids[2], ids[0]))
        assertEquals(listOf("Song c" to 0, "Song a" to 1), dao.songs(mine).first().map { it.title to it.position })

        playlists.rename(mine, "  Road Trip ")
        assertEquals("Road Trip", dao.playlist(mine).first()?.name)
        playlists.delete(mine)
        assertEquals(emptyList<Any>(), dao.songs(mine).first())
        assertEquals(listOf("Other"), dao.playlists().first().map { it.name })
    }

    /** Another device's song with a file there and a Spotify version: its file comes here later. */
    @Test
    fun aSyncedSongWithASpotifyVersionFindsItsFileToo() = runBlocking {
        val id = playlists.create("Synced", listOf(stream("a")))
        val item = dao.itemsNow(id).single()
        dao.replaceSongs(id, listOf(item.copy(path = "A/a.flac"), item))
        assertEquals("not here yet", 0, dao.relink(db.dao()))
        db.dao().upsertTracks(listOf(file(7, "A/a.flac", "Other Tags", "B", 100_000)))
        assertEquals(1, dao.relink(db.dao()))
        assertEquals(listOf(7L, null), dao.itemsNow(id).map { it.trackId })
    }

    /** A song whose file went and came back got a new ID: it had no cover and didn't play. */
    @Test
    fun songsFindTheirFileAgain() = runBlocking {
        db.dao().upsertTracks(
            listOf(
                file(1, "A/one.flac", "One", "A", 100_000).copy(coverKey = "e:one"),
                file(2, "A/two.flac", "Two", "A", 100_000).copy(isrc = "DEA000000002"),
                file(3, "A/three.flac", "Three", "A", 100_000),
                file(4, "A/four.flac", "Four", "A", 100_000),
                file(5, "A/five.flac", "Five", "A", 100_000)
            )
        )
        val id = playlists.create("Mine", (1L..5L).map(QueueSong::Library) + stream("a"))
        assertEquals("nothing is lost yet", 0, dao.relink(db.dao()))
        val modified = dao.playlistNow(id)?.modified

        db.dao().deleteTracks((1L..5L).toList())
        assertEquals(0, dao.relink(db.dao()))
        assertEquals("kept without their files", 6, dao.songs(id).first().size)
        db.dao().upsertTracks(
            listOf(
                file(11, "A/one.flac", "One", "A", 100_000).copy(coverKey = "e:one"),
                // Moved and renamed: by its ISRC, then by title, artist and length.
                file(12, "B/2.flac", "Two (Remastered)", "A", 90_000).copy(isrc = "DEA000000002"),
                file(13, "B/3.flac", "three", "a", 101_000),
                // Another length, and two that fit: not taken for it.
                file(14, "B/4.flac", "Four", "A", 200_000),
                file(15, "B/5.flac", "Five", "A", 100_000),
                file(16, "C/5.flac", "Five", "A", 100_000),
                file(17, "C/a.flac", "Song a", "A, B", 60_000)
            )
        )
        assertEquals(3, dao.relink(db.dao()))
        val songs = dao.songs(id).first()
        assertEquals(listOf(11L, 12L, 13L), songs.take(3).map { it.trackId })
        assertEquals(listOf("One", "Two (Remastered)", "three", null, null, null), songs.map { it.fileTitle })
        assertEquals("e:one", songs[0].coverKey)
        assertEquals("a Spotify song stays one", null, songs[5].trackId)
        assertEquals("the sync names the file's new place", "B/3.flac", dao.itemsNow(id)[2].path)
        assertEquals("not a change for the sync", modified, dao.playlistNow(id)?.modified)
        assertEquals(0, dao.relink(db.dao()))
    }
}
