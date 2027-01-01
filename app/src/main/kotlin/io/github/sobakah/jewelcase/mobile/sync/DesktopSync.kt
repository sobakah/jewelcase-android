package io.github.sobakah.jewelcase.mobile.sync

import io.github.sobakah.jewelcase.mobile.core.splitStreamedArtists
import io.github.sobakah.jewelcase.mobile.library.SongFinder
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
import io.github.sobakah.jewelcase.mobile.library.findSong
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The folder the sync files are in (the system's folder picker in the app). */
interface SyncFolder {
    /** The sync files there, by name, but [own] (large, and nothing new to its writer). Throws [IOException]. */
    suspend fun files(own: String): Map<String, String>

    /** Writes [name] whole (a temporary file renamed into place). Throws [IOException]. */
    suspend fun write(name: String, text: String)

    /** The sync files' dates (name to last change, Unix ms), without reading them. Throws [IOException]. */
    suspend fun dates(): Map<String, Long> = emptyMap()
}

/**
 * Whether another device's file changed since the last sync: [seen] its files' dates then,
 * [now] as they are ([own]: this phone's file, which doesn't count).
 */
fun othersChanged(seen: Map<String, Long>, now: Map<String, Long>, own: String): Boolean =
    now.filterKeys { it != own } != seen.filterKeys { it != own }

/** What the sync reads and changes (Room in the app). */
interface SyncStore : SongFinder {
    suspend fun decisions(): List<MatchDecisionEntity>
    suspend fun forgotten(): List<ForgottenChoiceEntity>
    suspend fun setDecision(decision: MatchDecisionEntity)
    suspend fun clearDecision(uri: String, at: Long)

    suspend fun tracksById(ids: List<Long>): List<TrackEntity>

    /** A Spotify song's length as this phone knows it; null: unknown. */
    suspend fun spotifyLength(uri: String): Long?

    suspend fun releases(): List<MbReleaseEntity>
    suspend fun isrcs(): List<MbIsrcEntity>
    suspend fun saveRelease(release: MbReleaseEntity, isrcs: List<MbIsrcEntity>)

    suspend fun lyrics(): List<OnlineLyricsEntity>
    suspend fun saveLyrics(lyrics: OnlineLyricsEntity)

    suspend fun ownPlays(): List<PlayLogEntity>
    suspend fun remotePlayIds(): Set<String>
    suspend fun skippedPlayIds(): Set<String>
    suspend fun addPlays(plays: List<PlayLogEntity>)

    /** Links plays without their song here to it, by title and artist. */
    suspend fun relinkPlays()

    /** Artist names known now, to split a play's joined ones with. */
    suspend fun artistNames(): List<String>

    /** Where only the joined names came, plays and playlists' songs take Spotify's list of them. */
    suspend fun takeSpotifysLists()

    suspend fun playlists(): List<LocalPlaylistEntity>
    suspend fun items(playlistId: Long): List<LocalPlaylistItemEntity>
    suspend fun deletedPlaylists(): List<LocalPlaylistDeletedEntity>
    suspend fun setSyncId(playlistId: Long, syncId: String)
    suspend fun replacePlaylist(playlist: LocalPlaylistEntity, items: List<LocalPlaylistItemEntity>)
    suspend fun deletePlaylist(playlistId: Long)
    suspend fun markDeleted(syncId: String, at: Long)

    suspend fun aliases(): String
    suspend fun setAliases(text: String)
}

/**
 * The sync with the desktop Jewelcase (docs/SYNC.md; the owner's choice: sync files in a
 * folder both reach). Reads the other devices' files, merges what they know (choices and lyrics
 * by the latest time per song, ISRCs by release, plays by id, playlists by UUID, the desktop's
 * aliases whole), then writes this phone's own file from the merged state.
 */
class DesktopSync(
    private val store: SyncStore,
    private val device: String,
    private val name: String,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** Another device's file in the folder; [synced]: read (switched on in Settings). */
    data class Device(val id: String, val name: String, val written: Long, val synced: Boolean)

    /** What a sync did: the other devices' files found, and files skipped (unreadable). */
    data class Result(val devices: List<Device>, val skipped: List<String>) {
        /** The names of the devices synced with. */
        val synced: List<String> get() = devices.filter { it.synced }.map { it.name }
    }

    /**
     * Reads the files of the devices [synced] says (by ID: switched on in Settings), merges
     * them, and writes this phone's own file. Every device is listed, the others as not
     * synced; what came from one before stays.
     */
    suspend fun sync(folder: SyncFolder, synced: (String) -> Boolean = { true }): Result =
        withContext(Dispatchers.Default) {
            // Not on the main thread: the files hold every lyric and play, megabytes of JSON.
            val own = SyncFile.fileName(device)
            val others = mutableListOf<SyncFile>()
            val skipped = mutableListOf<String>()
            for ((fileName, text) in folder.files(own)) {
                val file = SyncJson.decode(text)
                if (file == null || file.device == device) skipped += fileName else others += file
            }
            ensureSyncIds()
            others.filter { synced(it.device) }.sortedBy { it.written }.forEach { merge(it) }
            if (others.any { synced(it.device) }) {
                store.relinkPlays()
                store.takeSpotifysLists()
            }
            folder.write(own, SyncJson.encode(snapshot()))
            val devices = others.sortedByDescending { it.written }
                .map { Device(it.device, it.name.ifEmpty { it.device }, it.written, synced(it.device)) }
            Result(devices, skipped)
        }

    // Reading ----------------------------------------------------------------------------------

    private suspend fun merge(file: SyncFile) {
        mergeChoices(file.choices)
        mergeIsrcs(file.isrcs)
        mergeLyrics(file.lyrics)
        file.aliases?.takeIf { it.isNotBlank() && it != store.aliases() }?.let { store.setAliases(it) }
        mergePlays(file.plays)
        mergePlaylists(file.playlists)
    }

    private suspend fun mergeChoices(choices: List<SyncFile.Choice>) {
        val known = store.decisions().associate { it.uri to it.at } + store.forgotten().associate { it.uri to it.at }
        for (choice in choices) {
            if (choice.at <= (known[choice.uri] ?: Long.MIN_VALUE)) continue
            when (choice.choice) {
                "spotify" -> store.setDecision(
                    MatchDecisionEntity(choice.uri, null, MatchDecisionEntity.SPOTIFY, choice.at)
                )

                // A file this phone doesn't have: nothing to play from here.
                "file" -> choice.file?.let { find(it) }?.let {
                    store.setDecision(MatchDecisionEntity(choice.uri, it.id, MatchDecisionEntity.LIBRARY, choice.at))
                }

                else -> store.clearDecision(choice.uri, choice.at)
            }
        }
    }

    private suspend fun mergeIsrcs(releases: List<SyncFile.Release>) {
        val known = store.releases().associate { it.releaseId to it.fetchedAt }
        for (release in releases) {
            val at = release.checked * MS
            if (at <= (known[release.release] ?: Long.MIN_VALUE)) continue
            store.saveRelease(
                MbReleaseEntity(release.release, at, ok = release.isrcs.isNotEmpty()),
                release.isrcs.map { (disc, position, isrc) -> MbIsrcEntity(release.release, disc, position, isrc) }
            )
        }
    }

    private suspend fun mergeLyrics(lyrics: List<SyncFile.Lyrics>) {
        val known = store.lyrics().associateBy { it.uri }
        for (l in lyrics) {
            val at = l.checked * MS
            val mine = known[l.uri]
            if (mine != null && at <= mine.checked) continue
            store.saveLyrics(
                OnlineLyricsEntity(
                    uri = l.uri,
                    checked = at,
                    found = l.found,
                    synced = l.synced,
                    plain = l.plain,
                    instrumental = l.instrumental,
                    // The desktop gives no romanization: this phone's own stays.
                    romanized = l.romanized ?: mine?.romanized,
                    romanizationChecked = if (l.romanized != null) at else mine?.romanizationChecked
                )
            )
        }
    }

    private suspend fun mergePlays(plays: List<SyncFile.Play>) {
        val have = store.remotePlayIds() + store.skippedPlayIds()
        val new = plays.filter { it.id !in have && !it.id.startsWith("$device:") }
        if (new.isEmpty()) return
        val split = splitArtists(new)
        store.addPlays(
            new.map { p ->
                val track = p.path?.let { store.trackByPath(it) }
                PlayLogEntity(
                    played = p.played,
                    msPlayed = p.msPlayed,
                    // The song's length (the file doesn't say; a Spotify song replayed needs it).
                    durationMs = track?.durationMs ?: p.uri?.let { store.spotifyLength(it) } ?: 0,
                    trackId = track?.id,
                    spotifyUri = p.uri,
                    title = p.title,
                    artist = p.artist,
                    album = p.album,
                    albumArtist = p.albumArtist,
                    genre = p.genre,
                    imageUrl = null,
                    remoteId = p.id,
                    artists = p.artists.ifEmpty { split[p.id].orEmpty() }
                )
            }
        )
    }

    /** The artists of Spotify songs' plays from a Jewelcase that doesn't list them (up to 1.5.1), by the play's ID. */
    private suspend fun splitArtists(plays: List<SyncFile.Play>): Map<String, List<String>> {
        val joined = plays.filter { it.uri != null && it.artists.isEmpty() && it.artist != null }
        if (joined.isEmpty()) return emptyMap()
        // Their album artist is the first of them, or all in one where Jewelcase didn't know the first.
        val first = joined.mapNotNull { play -> play.albumArtist?.takeIf { play.artist!!.startsWith("$it, ") } }
        val known = (store.artistNames() + first).map { it.lowercase(Locale.ROOT) }
        return joined.map { it.id }.zip(splitStreamedArtists(joined.map { it.artist!! }, known)).toMap()
    }

    private suspend fun mergePlaylists(playlists: List<SyncFile.Playlist>) {
        for (remote in playlists) {
            // Read again for each: an earlier entry may have changed it.
            val local = store.playlists().firstOrNull { it.syncId == remote.id }
            val deletedAt = store.deletedPlaylists().firstOrNull { it.syncId == remote.id }?.at
            val localAt = maxOf(local?.modified ?: Long.MIN_VALUE, deletedAt ?: Long.MIN_VALUE)
            if (remote.modified <= localAt) continue
            if (remote.deleted) {
                local?.let { store.deletePlaylist(it.id) }
                store.markDeleted(remote.id, remote.modified)
                continue
            }
            // Its own cover stays (covers aren't synced); a link to Spotify comes along, but a
            // file without one (an older Jewelcase) doesn't take this one's away.
            val spotify = remote.spotify ?: local?.spotifyId
            val entity = LocalPlaylistEntity(
                id = local?.id ?: 0,
                name = remote.name,
                created = local?.created ?: remote.created,
                modified = remote.modified,
                syncId = remote.id,
                cover = local?.cover,
                spotifyId = spotify,
                spotifySnapshot = local?.spotifySnapshot?.takeIf { spotify == local.spotifyId }
            )
            store.replacePlaylist(entity, remote.songs.map { item(it, remote.modified) })
        }
    }

    private suspend fun item(song: SyncFile.PlaylistSong, at: Long): LocalPlaylistItemEntity {
        val file = song.path?.let {
            find(
                SyncFile.SongFile(
                    it,
                    song.isrc,
                    song.title,
                    song.artists.joinToString(", "),
                    song.album,
                    song.durationMs
                )
            )
        }
        return LocalPlaylistItemEntity(
            playlistId = 0,
            position = 0,
            trackId = file?.id,
            spotifyUri = song.uri,
            title = song.title,
            artists = song.artists,
            album = song.album,
            durationMs = song.durationMs,
            imageUrl = song.imageUrl,
            added = at,
            path = song.path,
            isrc = song.isrc
        )
    }

    /** This phone's file for another device's song. */
    private suspend fun find(song: SyncFile.SongFile): TrackEntity? =
        store.findSong(song.path, song.isrc, song.title, song.artist, song.durationMs)

    // Writing ----------------------------------------------------------------------------------

    /** Every local playlist gets its UUID before it goes into a file. */
    private suspend fun ensureSyncIds() {
        store.playlists().filter {
            it.syncId.isEmpty()
        }.forEach { store.setSyncId(it.id, UUID.randomUUID().toString()) }
    }

    private suspend fun snapshot(): SyncFile {
        val decisions = store.decisions()
        val files = store.tracksById(decisions.mapNotNull { it.trackId }.distinct()).associateBy { it.id }
        val choices = decisions.map { d ->
            when (d.decision) {
                MatchDecisionEntity.LIBRARY -> SyncFile.Choice(
                    d.uri,
                    "file",
                    d.trackId?.let(files::get)?.let(::songFile),
                    d.at
                )

                else -> SyncFile.Choice(d.uri, "spotify", null, d.at)
            }
        }.filter { it.choice != "file" || it.file != null } +
            store.forgotten().map { SyncFile.Choice(it.uri, null, null, it.at) }

        val isrcs = store.isrcs().groupBy { it.releaseId }
        val releases = store.releases().map { r ->
            SyncFile.Release(
                r.releaseId,
                r.fetchedAt / MS,
                isrcs[r.releaseId].orEmpty().map {
                    Triple(it.disc, it.number, it.isrc)
                }
            )
        }
        val lyrics = store.lyrics().map { l ->
            SyncFile.Lyrics(l.uri, l.checked / MS, l.found, l.synced, l.plain, l.instrumental, l.romanized)
        }
        val playTracks = store.ownPlays().let { plays ->
            plays to store.tracksById(plays.mapNotNull { it.trackId }.distinct()).associateBy { it.id }
        }
        val plays = playTracks.first.map { p ->
            SyncFile.Play(
                "$device:${p.id}", p.played, p.msPlayed, p.title, p.artist, p.album, p.albumArtist, p.genre,
                p.spotifyUri, p.trackId?.let(playTracks.second::get)?.relativePath, p.artists
            )
        }
        val alive = store.playlists()
        val playlists = alive.map { p ->
            SyncFile.Playlist(
                p.syncId,
                p.name,
                p.created,
                p.modified,
                deleted = false,
                songs = store.items(p.id).map { i ->
                    SyncFile.PlaylistSong(
                        i.spotifyUri,
                        i.path,
                        i.isrc,
                        i.title,
                        i.artists,
                        i.album,
                        i.durationMs,
                        i.imageUrl
                    )
                },
                spotify = p.spotifyId
            )
        } +
            store.deletedPlaylists().filter { d -> alive.none { it.syncId == d.syncId } }.map {
                SyncFile.Playlist(it.syncId, "", it.at, it.at, deleted = true, songs = emptyList())
            }
        return SyncFile(
            device = device,
            name = name,
            written = clock(),
            choices = choices,
            isrcs = releases,
            lyrics = lyrics,
            aliases = null,
            plays = plays,
            playlists = playlists
        )
    }

    private fun songFile(t: TrackEntity) =
        SyncFile.SongFile(t.relativePath, t.isrc, t.title, t.artist, t.album, t.durationMs)

    private companion object {
        const val MS = 1000L
    }
}
