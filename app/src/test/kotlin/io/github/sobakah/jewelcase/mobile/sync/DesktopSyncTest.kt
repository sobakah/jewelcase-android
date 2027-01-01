package io.github.sobakah.jewelcase.mobile.sync

import io.github.sobakah.jewelcase.mobile.library.db.ForgottenChoiceEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistDeletedEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbIsrcEntity
import io.github.sobakah.jewelcase.mobile.library.db.MbReleaseEntity
import io.github.sobakah.jewelcase.mobile.library.db.OnlineLyricsEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import io.github.sobakah.jewelcase.mobile.library.db.libraryTrack
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The sync with the desktop (docs/SYNC.md) against an in-memory store and folder. */
class DesktopSyncTest {
    private class Folder : SyncFolder {
        val files = linkedMapOf<String, String>()

        override suspend fun files(own: String) = files - own

        override suspend fun write(name: String, text: String) {
            files[name] = text
        }
    }

    private class Store : SyncStore {
        val decisions = mutableMapOf<String, MatchDecisionEntity>()
        val forgotten = mutableMapOf<String, ForgottenChoiceEntity>()
        val tracks = mutableListOf<TrackEntity>()
        val releases = mutableMapOf<String, MbReleaseEntity>()
        val isrcs = mutableListOf<MbIsrcEntity>()
        val lyrics = mutableMapOf<String, OnlineLyricsEntity>()
        val plays = mutableListOf<PlayLogEntity>()
        val skipped = mutableSetOf<String>()
        var relinked = 0
        val playlists = mutableMapOf<Long, LocalPlaylistEntity>()
        val items = mutableMapOf<Long, List<LocalPlaylistItemEntity>>()
        val deleted = mutableMapOf<String, Long>()
        var aliases = ""
        val lengths = mutableMapOf<String, Long>()
        private var nextId = 100L

        override suspend fun decisions() = decisions.values.toList()
        override suspend fun forgotten() = forgotten.values.toList()
        override suspend fun setDecision(decision: MatchDecisionEntity) {
            forgotten.remove(decision.uri)
            decisions[decision.uri] = decision
        }
        override suspend fun clearDecision(uri: String, at: Long) {
            decisions.remove(uri)
            forgotten[uri] = ForgottenChoiceEntity(uri, at)
        }
        override suspend fun tracksById(ids: List<Long>) = tracks.filter { it.id in ids }
        override suspend fun trackByPath(path: String) = tracks.firstOrNull { it.relativePath == path }
        override suspend fun tracksByIsrc(isrc: String) = tracks.filter { it.isrc == isrc }
        override suspend fun tracksNamed(title: String, artist: String) =
            tracks.filter { it.title.equals(title, true) && it.artist.equals(artist, true) }
        override suspend fun spotifyLength(uri: String) = lengths[uri]
        override suspend fun releases() = releases.values.toList()
        override suspend fun isrcs() = isrcs.toList()
        override suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>) {
            this.isrcs.removeAll { it.releaseId == release.releaseId }
            this.isrcs += isrcs
            releases[release.releaseId] = release
        }
        override suspend fun lyrics() = lyrics.values.toList()
        override suspend fun saveLyrics(lyrics: OnlineLyricsEntity) {
            this.lyrics[lyrics.uri] = lyrics
        }
        override suspend fun ownPlays() = plays.filter { it.remoteId == null }
        override suspend fun remotePlayIds() = plays.mapNotNull { it.remoteId }.toSet()
        override suspend fun skippedPlayIds() = skipped.toSet()
        override suspend fun addPlays(plays: List<PlayLogEntity>) {
            plays.forEach { p -> this.plays += p.copy(id = nextId++) }
        }
        override suspend fun relinkPlays() {
            relinked++
        }
        val artistNames = mutableListOf<String>()
        override suspend fun artistNames() = artistNames.toList()
        override suspend fun takeSpotifysLists() = Unit

        override suspend fun playlists() = playlists.values.toList()
        override suspend fun items(playlistId: Long) = items[playlistId].orEmpty()
        override suspend fun deletedPlaylists() = deleted.map { (id, at) -> LocalPlaylistDeletedEntity(id, at) }
        override suspend fun setSyncId(playlistId: Long, syncId: String) {
            playlists[playlistId] = playlists.getValue(playlistId).copy(syncId = syncId)
        }
        override suspend fun replacePlaylist(playlist: LocalPlaylistEntity, items: List<LocalPlaylistItemEntity>) {
            val id = if (playlist.id == 0L) nextId++ else playlist.id
            playlists[id] = playlist.copy(id = id)
            this.items[id] = items
            // As Room's: back from another device, no longer deleted here.
            deleted.remove(playlist.syncId)
        }
        override suspend fun deletePlaylist(playlistId: Long) {
            playlists.remove(playlistId)
            items.remove(playlistId)
        }
        override suspend fun markDeleted(syncId: String, at: Long) {
            deleted[syncId] = at
        }
        override suspend fun aliases() = aliases
        override suspend fun setAliases(text: String) {
            aliases = text
        }
    }

    private fun track(id: Long, path: String, title: String, isrc: String? = null) = libraryTrack(id, path, title)
        .copy(artist = "RM", album = "Indigo", albumArtist = "RM", isrc = isrc, durationMs = 200_000)

    private val store = Store()
    private val folder = Folder()
    private val phone = DesktopSync(store, "phone", "Jewelcase Mobile") { 5_000_000 }

    private fun desktop(file: SyncFile) {
        folder.files[SyncFile.fileName(file.device)] = SyncJson.encode(file)
    }

    private fun desktopFile(
        choices: List<SyncFile.Choice> = emptyList(),
        isrcs: List<SyncFile.Release> = emptyList(),
        lyrics: List<SyncFile.Lyrics> = emptyList(),
        plays: List<SyncFile.Play> = emptyList(),
        playlists: List<SyncFile.Playlist> = emptyList(),
        aliases: String? = null
    ) = SyncFile("desk", "Jewelcase", 4_000_000, choices, isrcs, lyrics, aliases, plays, playlists)

    @Test
    fun choicesTheLatestWinsAndAFileIsFoundByItsPath() = runBlocking {
        store.tracks += track(7, "RM/Indigo/01 Yun.flac", "Yun")
        store.decisions["spotify:track:old"] = MatchDecisionEntity("spotify:track:old", null, "spotify", 3_000)
        store.decisions["spotify:track:new"] = MatchDecisionEntity("spotify:track:new", null, "spotify", 9_000)
        desktop(
            desktopFile(
                choices = listOf(
                    SyncFile.Choice(
                        "spotify:track:old",
                        "file",
                        SyncFile.SongFile("RM/Indigo/01 Yun.flac", null, "Yun", "RM", "Indigo", 200_000),
                        4_000
                    ),
                    SyncFile.Choice("spotify:track:new", null, null, 8_000),
                    SyncFile.Choice("spotify:track:gone", null, null, 1_000),
                    // A file this phone doesn't have: not used.
                    SyncFile.Choice(
                        "spotify:track:x",
                        "file",
                        SyncFile.SongFile("No/such.flac", null, "No", "One", null, 1),
                        1
                    )
                )
            )
        )
        val result = phone.sync(folder)
        assertEquals(listOf("Jewelcase"), result.synced)
        assertEquals(
            MatchDecisionEntity("spotify:track:old", 7, "library", 4_000),
            store.decisions["spotify:track:old"]
        )
        // The phone's newer choice stays.
        assertEquals("spotify", store.decisions["spotify:track:new"]?.decision)
        assertEquals(1_000L, store.forgotten["spotify:track:gone"]?.at)
        assertNull(store.decisions["spotify:track:x"])

        // The phone's own file says it all back: the file by its path.
        val mine = SyncJson.decode(folder.files.getValue(SyncFile.fileName("phone")))!!
        assertEquals("RM/Indigo/01 Yun.flac", mine.choices.single { it.uri == "spotify:track:old" }.file?.path)
        assertEquals(null, mine.choices.single { it.uri == "spotify:track:gone" }.choice)
    }

    @Test
    fun aDeviceTurnedOffIsListedButNotRead() = runBlocking {
        desktop(
            desktopFile(
                lyrics = listOf(SyncFile.Lyrics("spotify:track:l", 2_000, true, "[00:01.00]Hi", null, false, null))
            )
        )
        val dev = SyncFile("dev", "Jewelcase Mobile Dev", 4_500_000, aliases = "A = B")
        desktop(dev)
        val result = phone.sync(folder) { it != "dev" }
        assertEquals(
            listOf(
                DesktopSync.Device("dev", "Jewelcase Mobile Dev", 4_500_000, synced = false),
                DesktopSync.Device("desk", "Jewelcase", 4_000_000, synced = true)
            ),
            result.devices
        )
        assertEquals(listOf("Jewelcase"), result.synced)
        assertEquals("[00:01.00]Hi", store.lyrics.getValue("spotify:track:l").synced)
        // Nothing of the device turned off: its aliases weren't taken.
        assertEquals("", store.aliases)
        // This phone's own file is written all the same.
        assertEquals(true, SyncFile.fileName("phone") in folder.files)
    }

    @Test
    fun aPlaylistBackFromAnotherDeviceIsWrittenAliveOnly() = runBlocking {
        store.deleted["p1"] = 30
        desktop(desktopFile(playlists = listOf(SyncFile.Playlist("p1", "Back", 1, 40, false, emptyList()))))
        phone.sync(folder)
        assertEquals("Back", store.playlists.values.single().name)
        val mine = SyncJson.decode(folder.files.getValue(SyncFile.fileName("phone")))!!
        assertEquals(listOf("p1" to false), mine.playlists.map { it.id to it.deleted })
    }

    @Test
    fun aPlaylistsLinkToSpotifyGoesBothWaysAndItsOwnCoverStays() = runBlocking {
        store.playlists[1] = LocalPlaylistEntity(1, "Mine", 1, 10, syncId = "p1", cover = "1-5.jpg", spotifyId = "sp1")
        store.playlists[2] = LocalPlaylistEntity(2, "Theirs", 1, 10, syncId = "p2", cover = "2-5.jpg")
        desktop(
            desktopFile(playlists = listOf(SyncFile.Playlist("p2", "Theirs Now", 1, 40, false, emptyList(), "sp2")))
        )
        phone.sync(folder)
        // Taken from the desktop: linked, its cover still here.
        assertEquals("sp2" to "2-5.jpg", store.playlists.getValue(2).let { it.spotifyId to it.cover })
        // Written: the link of each.
        val mine = SyncJson.decode(folder.files.getValue(SyncFile.fileName("phone")))!!
        assertEquals(mapOf("p1" to "sp1", "p2" to "sp2"), mine.playlists.associate { it.id to it.spotify })
    }

    @Test
    fun aPlaylistListedAliveAndDeletedKeepsTheNewerOne() = runBlocking {
        store.playlists[1] = LocalPlaylistEntity(1, "Old", created = 1, modified = 10, syncId = "p1")
        desktop(
            desktopFile(
                playlists = listOf(
                    SyncFile.Playlist("p1", "Kept", 1, 40, false, emptyList()),
                    SyncFile.Playlist("p1", "", 30, 30, true, emptyList())
                )
            )
        )
        phone.sync(folder)
        assertEquals("Kept", store.playlists.values.single().name)
    }

    @Test
    fun anotherDevicesPlayGetsTheSongsLengthNotTheTimePlayed() = runBlocking {
        store.tracks += track(7, "RM/Indigo/01 Yun.flac", "Yun")
        store.lengths["spotify:track:known"] = 215_000
        fun play(id: String, uri: String?, path: String?) =
            SyncFile.Play(id, 100, 40_000, "T", "A", null, null, null, uri, path)
        desktop(
            desktopFile(
                plays = listOf(
                    play("desk:1", null, "RM/Indigo/01 Yun.flac"),
                    play("desk:2", "spotify:track:known", null),
                    play("desk:3", "spotify:track:new", null)
                )
            )
        )
        phone.sync(folder)
        assertEquals(
            mapOf("desk:1" to 200_000L, "desk:2" to 215_000L, "desk:3" to 0L),
            store.plays.associate { it.remoteId to it.durationMs }
        )
    }

    @Test
    fun theFilesAreReadAndWrittenAwayFromTheCallersThread() {
        val caller = Executors.newSingleThreadExecutor { Thread(it, "caller") }
        var writtenOn = ""
        val watched = object : SyncFolder {
            override suspend fun files(own: String) = folder.files - own
            override suspend fun write(name: String, text: String) {
                writtenOn = Thread.currentThread().name
            }
        }
        try {
            runBlocking(caller.asCoroutineDispatcher()) { phone.sync(watched) }
        } finally {
            caller.shutdown()
        }
        // (Coroutines' debug mode adds " @coroutine#1" to the name.)
        assertFalse(writtenOn, writtenOn.isEmpty() || writtenOn.startsWith("caller"))
    }

    @Test
    fun onlyAnotherDevicesChangedFileCalls() {
        val own = SyncFile.fileName("phone")
        val seen = mapOf(own to 1L, "jewelcase-sync-desk.json" to 5L)
        // This phone's own file doesn't count.
        assertEquals(false, othersChanged(seen, mapOf(own to 9L, "jewelcase-sync-desk.json" to 5L), own))
        // The desktop wrote, a new device came, one went: each calls for a sync.
        assertEquals(true, othersChanged(seen, mapOf(own to 1L, "jewelcase-sync-desk.json" to 6L), own))
        assertEquals(true, othersChanged(seen, seen + ("jewelcase-sync-dev.json" to 2L), own))
        assertEquals(true, othersChanged(seen, mapOf(own to 1L), own))
        // Never synced: any file calls.
        assertEquals(true, othersChanged(emptyMap(), mapOf("jewelcase-sync-desk.json" to 5L), own))
    }

    @Test
    fun isrcsLyricsAndAliases() = runBlocking {
        store.releases["r1"] = MbReleaseEntity("r1", 1_000_000, ok = false)
        store.lyrics["spotify:track:l"] =
            OnlineLyricsEntity("spotify:track:l", 1_000_000, false, null, null, false, "mine", 1)
        desktop(
            desktopFile(
                isrcs = listOf(SyncFile.Release("r1", 2_000, listOf(Triple(1, 1, "KRA302300001")))),
                lyrics = listOf(SyncFile.Lyrics("spotify:track:l", 2_000, true, "[00:01.00]Hi", null, false, null)),
                aliases = "TOMORROW X TOGETHER = TXT"
            )
        )
        phone.sync(folder)
        assertEquals(listOf(MbIsrcEntity("r1", 1, 1, "KRA302300001")), store.isrcs)
        assertEquals(2_000_000L, store.releases.getValue("r1").fetchedAt)
        val lyrics = store.lyrics.getValue("spotify:track:l")
        assertEquals("[00:01.00]Hi", lyrics.synced)
        // The desktop gives no romanization: the phone's stays.
        assertEquals("mine", lyrics.romanized)
        assertEquals("TOMORROW X TOGETHER = TXT", store.aliases)
    }

    @Test
    fun playsOnceEachAndNeverTheSkippedOrOwnOnes() = runBlocking {
        store.tracks += track(7, "RM/Indigo/01 Yun.flac", "Yun")
        store.plays += PlayLogEntity(
            id = 1, played = 100, msPlayed = 30_000, durationMs = 200_000, trackId = 7, spotifyUri = null,
            title = "Yun", artist = "RM", album = "Indigo", albumArtist = "RM", genre = null, imageUrl = null
        )
        store.skipped += "desk:3"
        fun play(id: String) =
            SyncFile.Play(id, 200, 40_000, "Song", "A", null, null, null, null, "RM/Indigo/01 Yun.flac")
        desktop(desktopFile(plays = listOf(play("desk:1"), play("desk:2"), play("desk:3"), play("phone:1"))))
        phone.sync(folder)
        phone.sync(folder)
        assertEquals(listOf("desk:1", "desk:2"), store.plays.mapNotNull { it.remoteId })
        assertEquals(7L, store.plays.last().trackId)
        assertEquals("after each sync, those without a path by name", 2, store.relinked)
        // The phone writes only its own plays.
        val mine = SyncJson.decode(folder.files.getValue(SyncFile.fileName("phone")))!!
        assertEquals(listOf("phone:1"), mine.plays.map { it.id })
        assertEquals("RM/Indigo/01 Yun.flac", mine.plays.single().path)
    }

    @Test
    fun playlistsByUuidTheLatestWinsAndDeletionsHold() = runBlocking {
        store.tracks += track(7, "RM/Indigo/01 Yun.flac", "Yun")
        store.playlists[1] = LocalPlaylistEntity(1, "Old Name", created = 1, modified = 10, syncId = "p1")
        store.playlists[2] = LocalPlaylistEntity(2, "Mine", created = 1, modified = 10, syncId = "")
        store.deleted["p3"] = 50
        fun song(path: String?, uri: String?) =
            SyncFile.PlaylistSong(uri, path, null, "Yun", listOf("RM"), "Indigo", 200_000, null)
        desktop(
            desktopFile(
                playlists = listOf(
                    SyncFile.Playlist(
                        "p1",
                        "New Name",
                        1,
                        20,
                        false,
                        listOf(song("RM/Indigo/01 Yun.flac", null), song(null, "spotify:track:s"))
                    ),
                    SyncFile.Playlist("p2", "From the Desktop", 5, 5, false, listOf(song("Not/Here.flac", null))),
                    // Deleted here after the desktop's change: stays deleted.
                    SyncFile.Playlist("p3", "Back?", 1, 40, false, emptyList())
                )
            )
        )
        phone.sync(folder)
        assertEquals("New Name", store.playlists.getValue(1).name)
        assertEquals(listOf(7L, null), store.items.getValue(1).map { it.trackId })
        assertEquals("spotify:track:s", store.items.getValue(1)[1].spotifyUri)
        val fromDesktop = store.playlists.values.single { it.syncId == "p2" }
        assertEquals("From the Desktop", fromDesktop.name)
        // A song the phone doesn't have keeps its path for the way back.
        assertEquals("Not/Here.flac", store.items.getValue(fromDesktop.id).single().path)
        assertEquals(null, store.playlists.values.firstOrNull { it.syncId == "p3" })
        // A playlist of the phone's own got its UUID.
        assertEquals(true, store.playlists.getValue(2).syncId.isNotEmpty())

        // Deleted on the desktop later: gone here too.
        desktop(desktopFile(playlists = listOf(SyncFile.Playlist("p1", "", 30, 30, true, emptyList()))))
        phone.sync(folder)
        assertEquals(null, store.playlists[1])
        assertEquals(30L, store.deleted["p1"])
        val mine = SyncJson.decode(folder.files.getValue(SyncFile.fileName("phone")))!!
        assertEquals(true, mine.playlists.single { it.id == "p1" }.deleted)
    }

    @Test
    fun filesThatArentOursOrNewerAreSkipped() = runBlocking {
        folder.files["jewelcase-sync-other.json"] = "{ not json"
        folder.files["jewelcase-sync-later.json"] = """{"format":"jewelcase-sync","version":99,"device":"later"}"""
        val result = phone.sync(folder)
        assertEquals(listOf("jewelcase-sync-other.json", "jewelcase-sync-later.json"), result.skipped)
        assertEquals(true, folder.files.containsKey(SyncFile.fileName("phone")))
    }

    /** A file the desktop Jewelcase wrote (its own test, from this phone's file), as it is. */
    private val fromTheDesktop = javaClass.getResource("/sync/from-the-desktop.json")!!.readText()

    @Test
    fun readsAFileTheDesktopWrote() = runBlocking {
        folder.files["jewelcase-sync-desk.json"] = fromTheDesktop
        val result = phone.sync(folder)
        assertEquals(listOf("Jewelcase"), result.synced)
        assertEquals("TXT = TOMORROW X TOGETHER", store.aliases)
        val playlist = store.playlists.values.single { it.syncId == "desk-list-1" }
        assertEquals("From the Desktop", playlist.name)
        assertEquals(
            listOf("Northern Lights/Dawn Chorus/03 Lantern.flac", "Somewhere/Else.flac"),
            store.items.getValue(playlist.id).map {
                it.path
            }
        )
        // Names with commas, which nothing here knows.
        assertEquals(
            listOf(
                listOf("Kali Uchis", "Tyler, The Creator"),
                listOf("Northern Lights", "Salt, Pepper & Co"),
                emptyList()
            ),
            store.plays.sortedBy { it.played }.map { it.artists }
        )
    }

    /** Jewelcase up to 1.5.1 writes a play's artists only joined with commas. */
    @Test
    fun spotifySongsPlayedOnAnOlderDesktopAreSplitByTheNamesKnown() = runBlocking {
        fun play(id: Int, artist: String, albumArtist: String?, uri: String?) =
            SyncFile.Play("desk:$id", id.toLong(), 30_000, "T", artist, null, albumArtist, null, uri, null)
        store.artistNames += "Earth, Wind & Fire"
        desktop(
            desktopFile(
                plays = listOf(
                    play(1, "Kali Uchis, Earth, Wind & Fire", "Kali Uchis", "spotify:track:a"),
                    play(2, "Tyler, The Creator, Kali Uchis", "Tyler, The Creator", "spotify:track:b"),
                    play(3, "RM, Youjeen", "RM", null),
                    // Without a known first artist the album's were all of them.
                    play(4, "RM, eAeon", "RM, eAeon", "spotify:track:c")
                )
            )
        )
        phone.sync(folder)
        assertEquals(
            listOf(
                listOf("Kali Uchis", "Earth, Wind & Fire"),
                listOf("Tyler, The Creator", "Kali Uchis"),
                emptyList(),
                listOf("RM", "eAeon")
            ),
            store.plays.sortedBy { it.played }.map { it.artists }
        )
    }

    @Test
    fun aPlaysArtistsAreWrittenOneByOne() = runBlocking {
        val artists = listOf("Tyler, The Creator", "Kali Uchis")
        store.plays += PlayLogEntity(
            1, 5, 30_000, 60_000, null, "spotify:track:a", "T",
            artists.joinToString(
                ", "
            ),
            null, artists[0], null, null,
            artists = artists
        )
        phone.sync(folder)
        val written = SyncJson.decode(folder.files.getValue(SyncFile.fileName("phone")))!!.plays.single()
        assertEquals(artists, written.artists)
    }
}
