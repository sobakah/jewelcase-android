package io.github.sobakah.jewelcase.mobile

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.LocalPlaylists
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.AlbumTrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbIsrcEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyOutboxEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.libraryTrack
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The Spotify and matching queries on a real (in-memory) SQLite. */
@RunWith(AndroidJUnit4::class)
class SpotifyDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()
    private val dao = db.spotifyDao()

    @After
    fun close() = db.close()

    private fun track(
        id: Long,
        title: String,
        isrc: String? = null,
        mbAlbumId: String? = null,
        disc: Int? = 1,
        isrcs: List<String> = listOfNotNull(isrc)
    ) = libraryTrack(id, title = title).copy(
        coverKey = "e:doc:$id",
        disc = disc,
        mbAlbumId = mbAlbumId,
        isrc = isrc,
        isrcs = isrcs,
        hasCover = true
    )

    private fun playlist(id: String, position: Int) = SpotifyPlaylistEntity(
        id = id, name = "P $id", ownerName = "me", owned = true, collaborative = false, snapshotId = "s",
        readSnapshotId = "s", total = 0, imageUrl = null, itemsHidden = false, position = position
    )

    private fun item(playlist: String, position: Int, uri: String) = PlaylistItemEntity(
        playlistId = playlist, position = position, uri = "spotify:track:$uri", title = "Song $uri",
        artists = listOf("A", "B"), album = "X", durationMs = 1000, isrc = null, imageUrl = null, addedAt = null,
        isLocal = false, isPlayable = true
    )

    /**
     * A match run that changes nothing writes nothing (Room would query and draw the playlist
     * screens again after any write); one that changes some writes only those.
     */
    @Test
    fun matchingAgainWritesOnlyWhatChanged() = runBlocking {
        val sql = db.openHelper.writableDatabase
        dao.replaceMatches(
            listOf(
                SpotifyMatchEntity("spotify:track:a", 1, sure = true),
                SpotifyMatchEntity("spotify:track:b", 2, sure = false),
                SpotifyMatchEntity("spotify:track:c", 3, sure = true)
            )
        )
        // Counts row writes as Room's own triggers see them.
        sql.execSQL("CREATE TEMP TABLE match_writes(n INTEGER)")
        for (event in listOf("INSERT", "UPDATE", "DELETE")) {
            sql.execSQL(
                "CREATE TEMP TRIGGER count_$event AFTER $event ON main.spotify_match " +
                    "BEGIN INSERT INTO match_writes VALUES (1); END"
            )
        }
        fun writes() = sql.query("SELECT count(*) FROM match_writes").use {
            it.moveToFirst()
            it.getInt(0)
        }

        dao.replaceMatches(
            listOf(
                SpotifyMatchEntity("spotify:track:c", 3, sure = true),
                SpotifyMatchEntity("spotify:track:a", 1, sure = true),
                SpotifyMatchEntity("spotify:track:b", 2, sure = false)
            )
        )
        assertEquals(0, writes())

        // b now sure, c gone, d new.
        dao.replaceMatches(
            listOf(
                SpotifyMatchEntity("spotify:track:a", 1, sure = true),
                SpotifyMatchEntity("spotify:track:b", 2, sure = true),
                SpotifyMatchEntity("spotify:track:d", 4, sure = false)
            )
        )
        assertEquals(3, writes())
        assertEquals(
            listOf(
                SpotifyMatchEntity("spotify:track:a", 1, sure = true),
                SpotifyMatchEntity("spotify:track:b", 2, sure = true),
                SpotifyMatchEntity("spotify:track:d", 4, sure = false)
            ),
            dao.allMatches().sortedBy { it.uri }
        )
    }

    @Test
    fun countsAndSourcesFollowMatchesAndDecisions() = runBlocking {
        db.dao().upsertTracks(listOf(track(1, "One"), track(2, "Two"), track(3, "Three")))
        db.dao().insertAlbums(
            listOf(
                AlbumEntity(
                    key = "x", groupKey = "x", title = "X", sortTitle = "x", edition = null, artistCredit = "A",
                    artistSort = "a", year = 2020, releaseType = "album", soundtrack = false, compilation = false,
                    mbAlbumId = null, durationMs = 1, trackCount = 1, coverKey = null, added = 1
                )
            )
        )
        db.dao().insertAlbumTracks(listOf(AlbumTrackEntity("x", 0, 1, 1)))
        dao.replaceItems(playlist("p", 1), (0..4).map { item("p", it, "s$it") })
        dao.replaceItems(playlist(SpotifyPlaylistEntity.LIKED_SONGS, -1), listOf(item("liked", 0, "s0")))
        dao.replaceMatches(
            listOf(
                SpotifyMatchEntity("spotify:track:s0", 1, sure = true),
                SpotifyMatchEntity("spotify:track:s1", 2, sure = false),
                SpotifyMatchEntity("spotify:track:s2", 3, sure = false),
                SpotifyMatchEntity("spotify:track:s3", 3, sure = true)
            )
        )
        // s2: the user confirmed; s3: the user wants Spotify; s4: picked a file by hand.
        dao.setDecision(MatchDecisionEntity("spotify:track:s2", 3, MatchDecisionEntity.LIBRARY))
        dao.setDecision(MatchDecisionEntity("spotify:track:s3", null, MatchDecisionEntity.SPOTIFY))
        dao.setDecision(MatchDecisionEntity("spotify:track:s4", 2, MatchDecisionEntity.LIBRARY))

        val rows = dao.playlistRows().first()
        assertEquals(listOf(SpotifyPlaylistEntity.LIKED_SONGS, "p"), rows.map { it.playlist.id })
        val p = rows[1]
        assertEquals(5, p.songCount)
        assertEquals(3, p.librarySongs) // s0, s2, s4
        assertEquals(1, p.likelySongs) // s1

        // Details: the playlists that play a file (a sure match or a choice; not Likely, not Spotify).
        assertEquals(listOf(SpotifyPlaylistEntity.LIKED_SONGS, "p"), dao.playlistsWith(1).map { it.id })
        assertEquals(listOf("p"), dao.playlistsWith(2).map { it.id }) // s4 chosen; s1 is only Likely
        assertEquals(listOf("p"), dao.playlistsWith(3).map { it.id }) // s2 chosen; s3 pinned to Spotify

        // Add to Playlist…: which playlists have a file (as Details) or a Spotify song already.
        assertEquals(
            mapOf(SpotifyPlaylistEntity.LIKED_SONGS to 1, "p" to 1),
            dao.holding(listOf(1), emptyList()).associate { it.playlistId to it.songs }
        )
        // s4 is chosen for file 2; s1 is only a Likely match of it.
        assertEquals(mapOf("p" to 1), dao.holding(listOf(2), emptyList()).associate { it.playlistId to it.songs })
        assertEquals(mapOf("p" to 2), dao.holding(listOf(2, 3), emptyList()).associate { it.playlistId to it.songs })
        assertEquals(
            mapOf("p" to 2),
            dao.holding(listOf(3), listOf("spotify:track:s3")).associate { it.playlistId to it.songs }
        )
        assertEquals(emptyList<Any>(), dao.holding(emptyList(), listOf("spotify:track:none")))
        // Taking them out again: where they are, by the same rules, the last first.
        assertEquals(listOf(4), dao.positionsHolding("p", listOf(2), emptyList()))
        assertEquals(listOf(4, 2), dao.positionsHolding("p", listOf(2, 3), emptyList()))
        assertEquals(listOf(3, 2), dao.positionsHolding("p", listOf(3), listOf("spotify:track:s3")))
        assertEquals(listOf(0), dao.positionsHolding(SpotifyPlaylistEntity.LIKED_SONGS, listOf(1), emptyList()))
        assertEquals(emptyList<Int>(), dao.positionsHolding("p", emptyList(), listOf("spotify:track:none")))
        assertEquals(listOf(true, false), listOf(1L, 2L).map { dao.likes(QueueSong.Library(it)) })
        val streams = listOf("s0", "s3").map { QueueSong.Stream("spotify:track:$it", "", emptyList(), null, 0, null) }
        assertEquals(listOf(true, false), streams.map { dao.likes(it) })
        // Details of a streamed song: the playlists that have it.
        assertEquals(
            listOf(SpotifyPlaylistEntity.LIKED_SONGS, "p"),
            dao.playlistsWithUri("spotify:track:s0").map {
                it.id
            }
        )
        assertEquals(listOf("p"), dao.playlistsWithUri("spotify:track:s3").map { it.id })
        assertEquals(emptyList<Any>(), dao.playlistsWithUri("spotify:track:none"))

        val items = dao.items("p").first()
        assertEquals(
            listOf(
                Source.Library(1, chosen = false),
                Source.Likely(2),
                Source.Library(3, chosen = true),
                Source.Spotify(pinned = true),
                Source.Library(2, chosen = true)
            ),
            items.map(Source::of)
        )
        assertEquals(listOf("A", "B"), items[0].artists)
        assertEquals("x", items[0].albumKey)
        assertEquals("e:doc:1", items[0].trackCoverKey)
        assertEquals("One", items[0].trackTitle)

        // The file picked for s4 is deleted: its decision goes with the next matching.
        db.dao().deleteTracks(listOf(2))
        dao.replaceMatches(emptyList())
        assertEquals(Source.Spotify(pinned = false), Source.of(dao.items("p").first()[4]))
        assertEquals(1, dao.playlistRows().first()[1].librarySongs) // s2 only: no matches now

        dao.queueOp(SpotifyOutboxEntity(playlistId = SpotifyPlaylistEntity.LIKED_SONGS, op = "{}", created = 1))
        dao.forgetAccount()
        assertEquals(emptyList<String>(), dao.pendingPlaylists())
        assertEquals(emptyList<Any>(), dao.playlistRows().first())
    }

    @Test
    fun musicBrainzIsrcsFillInForTheFiles() = runBlocking {
        val release = "11111111-2222-3333-4444-555555555555"
        db.dao().upsertTracks(
            listOf(
                track(
                    1,
                    "Has two",
                    isrc = "FILE00000001",
                    mbAlbumId = release,
                    isrcs = listOf("FILE00000001", "FILE00000009")
                ),
                track(2, "Gets two", mbAlbumId = release),
                track(3, "No disc tag", mbAlbumId = release, disc = null),
                track(4, "No release"),
                // Read before version 5: the first ISRC only, until the file is read again.
                track(5, "Old row", isrc = "FILE00000005", isrcs = emptyList())
            )
        )
        assertEquals(listOf(release), dao.releasesToLookUp(since = 0))
        dao.saveRelease(
            MbReleaseEntity(release, fetchedAt = 1000, ok = true),
            listOf(
                MbIsrcEntity(release, 1, 1, "MBZ000000001"),
                MbIsrcEntity(release, 1, 2, "MBZ000000002"),
                MbIsrcEntity(release, 1, 2, "MBZ000000022"),
                MbIsrcEntity(release, 1, 3, "MBZ000000003")
            )
        )
        val songs = dao.matchSongs()
        assertEquals("one song as among all", songs, songs.map { dao.matchSong(it.id) })
        val isrcs = songs.associate { it.id to it.isrcs.sorted() }
        // The file's own win, all of them; else all of MusicBrainz'; a missing disc number counts as disc 1.
        assertEquals(
            mapOf(
                1L to listOf("FILE00000001", "FILE00000009"),
                2L to listOf("MBZ000000002", "MBZ000000022"),
                3L to listOf("MBZ000000003"),
                4L to emptyList(),
                5L to listOf("FILE00000005")
            ),
            isrcs
        )
        // Looked up at 1000: not again until half a year later.
        assertEquals(emptyList<String>(), dao.releasesToLookUp(since = 999))
        assertEquals(listOf(release), dao.releasesToLookUp(since = 1000))
    }

    @Test
    fun searchForUseLibraryFile() = runBlocking {
        db.dao().upsertTracks(listOf(track(1, "Butterfly"), track(2, "Run"), track(3, "Butterfly (Prologue Mix)")))
        assertEquals(listOf(1L, 3L), dao.searchSongs("butter").first().map { it.id })
        assertEquals(3, dao.searchSongs("").first().size)
    }

    @Test
    fun aPlaylistGoneFromSpotifyUnlinksTheLocalPlaylistLinkedWithIt() = runBlocking {
        dao.replaceItems(playlist("gone", 0), emptyList())
        dao.replaceItems(playlist("kept", 1), emptyList())
        val local = db.localPlaylistDao()
        val a = local.insert(LocalPlaylistEntity(name = "A", created = 1, modified = 1, syncId = "a"))
        val b = local.insert(LocalPlaylistEntity(name = "B", created = 1, modified = 1, syncId = "b"))
        local.setLink(a, "gone", "s")
        local.setLink(b, "kept", "s")
        dao.deletePlaylists(listOf("gone"))
        assertEquals(null to null, local.playlistNow(a)?.let { it.spotifyId to it.spotifySnapshot })
        assertEquals("kept", local.playlistNow(b)?.spotifyId)
    }

    @Test
    fun theAlbumPagesDotFollowsThePlaylistsNotLikedSongs() = runBlocking {
        db.dao().upsertTracks((1L..6L).map { track(it, "T$it") })
        // 1: in a Spotify playlist by a sure match; 2: only a likely one; 3: in Liked Songs only;
        // 4: on the phone's playlist; 5: the user's choice for a Spotify song; 6: in none.
        dao.replaceItems(playlist("p", 1), listOf(item("p", 0, "a"), item("p", 1, "b"), item("p", 2, "e")))
        dao.replaceItems(playlist(SpotifyPlaylistEntity.LIKED_SONGS, -1), listOf(item("liked", 0, "c")))
        dao.replaceMatches(
            listOf(
                SpotifyMatchEntity("spotify:track:a", 1, sure = true),
                SpotifyMatchEntity("spotify:track:b", 2, sure = false),
                SpotifyMatchEntity("spotify:track:c", 3, sure = true)
            )
        )
        dao.setDecision(MatchDecisionEntity("spotify:track:e", 5, MatchDecisionEntity.LIBRARY))
        val local = db.localPlaylistDao()
        val mine = local.insert(LocalPlaylistEntity(name = "Mine", created = 1, modified = 1, syncId = "m"))
        local.append(
            mine,
            listOf(
                LocalPlaylistItemEntity(
                    playlistId = mine, position = 0, trackId = 4, spotifyUri = null, title = "T4",
                    artists = listOf("A"), album = "X", durationMs = 1000, imageUrl = null, added = 1
                ),
                LocalPlaylistItemEntity(
                    playlistId = mine, position = 0, trackId = null, spotifyUri = "spotify:track:f", title = "F",
                    artists = listOf("A"), album = "Y", durationMs = 1000, imageUrl = null, added = 1
                )
            ),
            at = 2
        )

        assertEquals(setOf(1L, 4L, 5L), dao.filesInPlaylists((1L..6L).toList()).first().toSet())
        val uris = listOf("a", "b", "c", "f", "g").map { "spotify:track:$it" }
        assertEquals(
            setOf("spotify:track:a", "spotify:track:b", "spotify:track:f"),
            dao.songsInPlaylists(uris).first().toSet()
        )
    }

    /** A Spotify song only in one of the phone's playlists finds its file as one in Spotify's does. */
    @Test
    fun songsInThePhonesPlaylistsAreMatchedToo() = runBlocking {
        db.dao().upsertTracks(listOf(track(1, "Mine", isrc = "I1")))
        dao.replaceItems(playlist("p", 0), listOf(item("p", 0, "both")))
        val local = db.localPlaylistDao()
        val playlists = LocalPlaylists(local, db.dao())
        val id = playlists.create("Local", listOf("both", "only").map(::stream) + QueueSong.Library(1))
        fun entry(isrc: String?) = LocalPlaylistItemEntity(
            playlistId = id, position = 0, trackId = null, spotifyUri = "spotify:track:both", title = "Both",
            artists = listOf("A"), album = null, durationMs = 1000, imageUrl = null, added = 1, isrc = isrc
        )
        local.append(id, listOf(entry("I2")), 2)

        val asked = dao.remoteSongs().associate { it.uri to it.isrc }
        assertEquals(mapOf("spotify:track:both" to "I2", "spotify:track:only" to null), asked)
        assertEquals(listOf("spotify:track:both", "spotify:track:only"), dao.localStreams().first())

        dao.replaceMatches(listOf(SpotifyMatchEntity("spotify:track:only", 1, sure = true)))
        val song = local.songs(id).first().first { it.spotifyUri == "spotify:track:only" }
        assertEquals(1L, song.matchTrackId)
    }

    private fun stream(id: String) = QueueSong.Stream("spotify:track:$id", "Song $id", listOf("A"), "X", 1_000, null)
}
