package io.github.sobakah.jewelcase.mobile

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbIsrcEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.libraryTrack
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.sync.DesktopSync
import io.github.sobakah.jewelcase.mobile.sync.RoomSyncStore
import io.github.sobakah.jewelcase.mobile.sync.SafSyncFolder
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Two devices syncing over one folder, with real databases and the Storage Access Framework. */
@RunWith(AndroidJUnit4::class)
class RoomSyncTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "sync-folder")
    private val provider = FolderProvider.over(root)
    private val folder = SafSyncFolder(provider.resolver, provider.tree)

    private inner class Device(val id: String) {
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        private val settings = File(context.cacheDir, "sync-test-$id-${System.nanoTime()}.preferences_pb")
        private val store = RoomSyncStore(db, Settings(PreferenceDataStoreFactory.create(produceFile = { settings })))

        fun sync() = runBlocking { DesktopSync(store, id, id) { 5_000 }.sync(folder) }
    }

    private val one = Device("one")
    private val two = Device("two")

    @After
    fun clean() {
        one.db.close()
        two.db.close()
        root.deleteRecursively()
    }

    @Test
    fun whatOneDeviceKnowsReachesTheOther() = runBlocking {
        File(root, "holiday.jpg").writeText("not the sync's")
        val song = libraryTrack(7, "RM/Indigo/01 Yun.flac", "Yun").copy(artist = "RM", albumArtist = "RM")
        one.db.dao().upsertTracks(listOf(song))
        two.db.dao().upsertTracks(listOf(song.copy(id = 9)))
        val stream = "spotify:track:s"
        one.db.spotifyDao().setDecision(MatchDecisionEntity("spotify:track:yun", 7, MatchDecisionEntity.LIBRARY, 10))
        one.db.spotifyDao().saveRelease(
            MbReleaseEntity("mb", 10, true),
            listOf(MbIsrcEntity("mb", 1, 1, "KRA302200001"))
        )
        one.db.spotifyDao().saveOnlineLyrics(OnlineLyricsEntity(stream, 10, true, "[00:01.00]Hi", null, false))
        one.db.statsDao().log(PlayLogEntity(0, 100, 30_000, 60_000, 7, null, "Yun", "RM", "X", "RM", null, null))
        val artists = listOf("Tyler, The Creator", "Kali Uchis")
        one.db.statsDao().log(
            PlayLogEntity(0, 200, 30_000, 60_000, null, stream, "S", "x", null, null, null, null, artists = artists)
        )
        val list = one.db.localPlaylistDao().insert(LocalPlaylistEntity(name = "Mine", created = 1, modified = 1))
        one.db.localPlaylistDao().insertItems(
            listOf(
                LocalPlaylistItemEntity(
                    0, list, 0, 7, null, "Yun",
                    listOf(
                        "RM"
                    ),
                    "X", 1000, null, 1, song.relativePath
                ),
                LocalPlaylistItemEntity(0, list, 1, null, stream, "S", listOf("A"), null, 1000, null, 1)
            )
        )

        one.sync()
        val result = two.sync()
        assertEquals(listOf("one"), result.synced)
        assertEquals(emptyList<String>(), result.skipped)
        val spotify = two.db.spotifyDao()
        assertEquals(listOf<Long?>(9), spotify.allDecisions().map { it.trackId })
        assertEquals(listOf("KRA302200001"), spotify.allIsrcs().map { it.isrc })
        assertEquals("[00:01.00]Hi", spotify.allOnlineLyrics().single().synced)
        val plays = two.db.statsDao().plays(0, 1_000)
        assertEquals(listOf<Long?>(9, null), plays.map { it.trackId })
        assertEquals(listOf(emptyList(), artists), plays.map { it.artists })
        val playlists = two.db.localPlaylistDao()
        val copy = playlists.all().single()
        assertEquals("Mine", copy.name)
        assertEquals(
            listOf(9L to null, null to stream),
            playlists.itemsNow(copy.id).map { it.trackId to it.spotifyUri }
        )

        // Again, both ways: nothing twice, and one file for each device.
        one.sync()
        two.sync()
        assertEquals(2, one.db.statsDao().plays(0, 1_000).size)
        assertEquals(1, one.db.localPlaylistDao().all().size)
        assertEquals(
            setOf("holiday.jpg", "jewelcase-sync-one.json", "jewelcase-sync-two.json"),
            root.list()!!.toSet()
        )

        // Deleted on one, gone from the other.
        playlists.deleteRemembering(copy.id, 9_000)
        two.sync()
        one.sync()
        assertEquals(emptyList<LocalPlaylistEntity>(), one.db.localPlaylistDao().all())
    }
}
