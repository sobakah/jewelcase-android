package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.core.spotifySearchQueries
import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyVersionEntity
import io.github.sobakah.jewelcase.mobile.matching.Matcher
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What finding a library song's Spotify version needs (Room in the app, a fake in the tests). */
interface VersionStore {
    suspend fun version(trackId: Long): SpotifyVersionEntity?
    suspend fun saveVersion(version: SpotifyVersionEntity)
    suspend fun knownUri(trackId: Long): String?
    suspend fun itemWithUri(uri: String): PlaylistItemEntity?
    suspend fun song(trackId: Long): MatchSongRow?
}

class RoomVersionStore(private val dao: SpotifyDao) : VersionStore {
    override suspend fun version(trackId: Long) = dao.version(trackId)
    override suspend fun saveVersion(version: SpotifyVersionEntity) = dao.saveVersion(version)
    override suspend fun knownUri(trackId: Long) = dao.knownUri(trackId)
    override suspend fun itemWithUri(uri: String) = dao.itemWithUri(uri)
    override suspend fun song(trackId: Long) = dao.matchSong(trackId)
}

/**
 * A library song's Spotify version, for adding it to a Spotify playlist (DESIGN.md §5.5;
 * Jewelcase's `find_version`): a URI already known to be the file (the user's choice, a sure
 * match), else what was found before (not found: asked again after 30 days), else Spotify's
 * search: `isrc:` first, then title and artist in Jewelcase's ways, [PAUSE_MS] apart, stopping at
 * a sure one. A result counts when the library's matching takes it for this very file; the best
 * by sureness, then by the closest length.
 */
class SpotifyVersions(
    private val api: SpotifyApi,
    private val matcher: Matcher,
    private val store: VersionStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep
) {
    /** A found version: its row for a playlist; [sure] false: to be confirmed. */
    data class Version(val item: PlaylistItemEntity, val sure: Boolean)

    /** Its version, or null when Spotify has none. Throws [IOException] (offline, a wait). */
    suspend fun find(trackId: Long): Version? = withContext(Dispatchers.IO) {
        // Not a Spotify "local file" (spotify:local:…): Spotify takes none in a playlist.
        store.knownUri(trackId)?.takeIf { !it.startsWith(LOCAL_URI) }?.let { uri ->
            store.itemWithUri(uri)?.takeIf { !it.isLocal }?.let { return@withContext Version(it, true) }
        }
        store.version(trackId)?.let { cached ->
            if (cached.uri != null) return@withContext Version(cached.item(), cached.sure)
            if (clock() - cached.checked < RETRY_NOT_FOUND_MS) return@withContext null
        }
        val song = store.song(trackId) ?: return@withContext null
        val found = search(song)
        store.saveVersion(
            SpotifyVersionEntity(
                trackId = trackId,
                uri = found?.first?.uri,
                sure = found?.second ?: false,
                title = found?.first?.title,
                artists = found?.first?.artists.orEmpty(),
                album = found?.first?.album,
                durationMs = found?.first?.durationMs ?: 0,
                imageUrl = found?.first?.imageUrl,
                checked = clock()
            )
        )
        found?.let { (spotify, sure) -> Version(spotify.item(), sure) }
    }

    private var lastSearch = 0L

    /** [PAUSE_MS] between two searches, also of two songs: many are looked for in a row. */
    private fun pause() {
        val wait = lastSearch + PAUSE_MS - clock()
        if (wait in 1..PAUSE_MS) sleep(wait)
        lastSearch = clock()
    }

    private suspend fun search(song: MatchSongRow): Pair<SpotifySong, Boolean>? {
        val title = song.title ?: return null
        // Jewelcase's queries (`search_queries`), the ISRC's first.
        val queries = listOfNotNull(song.isrcs.firstOrNull()?.let { "isrc:$it" }) +
            spotifySearchQueries(title, song.artist, song.albumArtist)
        var best: Pair<SpotifySong, Boolean>? = null
        for (query in queries) {
            pause()
            val results = api.searchSongs(query).filter { !it.isLocal && it.isPlayable }
            if (results.isEmpty()) continue
            val matches = matcher.find(
                results.map {
                    RemoteSong(it.title, it.artists, it.album, it.durationMs.coerceAtLeast(0).toULong(), it.isrc)
                }
            )
            val mine = results.zip(matches).filter { (_, match) -> match?.trackId == song.id }
                .map { (result, match) -> result to (match!!.confidence == MatchConfidence.SURE) }
                .sortedWith(compareBy({ !it.second }, { kotlin.math.abs(it.first.durationMs - song.durationMs) }))
            val first = mine.firstOrNull() ?: continue
            if (best == null || (first.second && !best.second)) best = first
            if (first.second) break
        }
        return best
    }

    private fun SpotifyVersionEntity.item() = PlaylistItemEntity(
        playlistId = "", position = 0, uri = uri!!, title = title.orEmpty(), artists = artists, album = album,
        durationMs = durationMs, isrc = null, imageUrl = imageUrl, addedAt = null, isLocal = false, isPlayable = true
    )

    private fun SpotifySong.item() = PlaylistItemEntity(
        playlistId = "", position = 0, uri = uri, title = title, artists = artists, album = album,
        durationMs = durationMs, isrc = isrc, imageUrl = imageUrl, addedAt = null, isLocal = false, isPlayable = true
    )

    /** Songs for a Spotify playlist: those found surely (and Spotify songs), likely ones to confirm, how many aren't there. */
    data class Prepared(val sure: List<PlaylistItemEntity>, val likely: List<PlaylistItemEntity>, val missing: Int)

    /** [songs] as a Spotify playlist takes them. Throws [IOException] (offline, a wait). */
    suspend fun prepare(songs: List<QueueSong>): Prepared {
        val sure = mutableListOf<PlaylistItemEntity>()
        val likely = mutableListOf<PlaylistItemEntity>()
        var missing = 0
        for (song in songs) {
            when (song) {
                is QueueSong.Stream -> sure += PlaylistItemEntity(
                    playlistId = "", position = 0, uri = song.uri, title = song.title, artists = song.artists,
                    album = song.album, durationMs = song.durationMs, isrc = null, imageUrl = song.imageUrl,
                    addedAt = null, isLocal = false, isPlayable = true
                )

                is QueueSong.Library -> when (val version = find(song.trackId)) {
                    null -> missing++
                    else -> if (version.sure) sure += version.item else likely += version.item
                }
            }
        }
        return Prepared(sure, likely, missing)
    }

    companion object {
        const val PAUSE_MS = 250L
        const val RETRY_NOT_FOUND_MS = 30L * 24 * 3_600_000
        const val LOCAL_URI = "spotify:local:"
    }
}
