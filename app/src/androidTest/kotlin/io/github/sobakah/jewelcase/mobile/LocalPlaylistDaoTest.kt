package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.LocalPlaylists
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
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
}
