package io.github.sobakah.jewelcase.mobile.matching

import io.github.sobakah.jewelcase.mobile.core.LibraryIndex
import io.github.sobakah.jewelcase.mobile.core.LocalSong
import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.core.SongMatch
import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A song from elsewhere as the library's matching takes it. */
fun remoteSong(title: String, artists: List<String>, album: String?, durationMs: Long, isrc: String?) =
    RemoteSong(title, artists, album, durationMs.coerceAtLeast(0).toULong(), isrc)

fun SpotifySong.toRemote() = remoteSong(title, artists, album, durationMs, isrc)

/** What the matcher reads and writes (Room in the app). */
interface MatchStore {
    suspend fun matchSongs(): List<MatchSongRow>

    suspend fun remoteSongs(): List<RemoteSongRow>

    suspend fun replaceMatches(matches: List<SpotifyMatchEntity>)
}

/**
 * Matches every Spotify song once against the whole library (DESIGN.md §5.4, Rust
 * `LibraryIndex`: Jewelcase's rules) and keeps the result. Run after a sync, after a scan that
 * changed something, and after new ISRCs came from MusicBrainz; a few hundred songs against a
 * few hundred files take milliseconds.
 */
class Matcher(
    private val store: MatchStore,
    /** lyrembed's aliases from the desktop's sync (docs/SYNC.md); empty: none. */
    private val aliases: suspend () -> String = { "" }
) {
    data class Result(val songs: Int, val sure: Int, val likely: Int)

    /** One run at a time: an older one finishing last would drop the matches of songs just added. */
    private val running = Mutex()

    suspend fun run(): Result = running.withLock { matchAll() }

    private suspend fun matchAll(): Result = withContext(Dispatchers.Default) {
        val remotes = store.remoteSongs()
        val matches = if (remotes.isEmpty()) {
            emptyList()
        } else {
            val found = LibraryIndex(localSongs(), aliases()).use { index ->
                index.findAll(remotes.map { remoteSong(it.title, it.artists, it.album, it.durationMs, it.isrc) })
            }
            remotes.zip(found).mapNotNull { (remote, match) ->
                match?.let { SpotifyMatchEntity(remote.uri, it.trackId, it.confidence == MatchConfidence.SURE) }
            }
        }
        store.replaceMatches(matches)
        Result(remotes.size, matches.count { it.sure }, matches.count { !it.sure })
    }

    /** The song in the library that each of [songs] surely is, if any. */
    suspend fun findSure(songs: List<RemoteSong>): List<Long?> =
        find(songs).map { match -> match?.takeIf { it.confidence == MatchConfidence.SURE }?.trackId }

    /** The library copy of each of [songs] (Spotify search results), sure or likely; nothing is kept. */
    suspend fun find(songs: List<RemoteSong>): List<SongMatch?> = withContext(Dispatchers.Default) {
        if (songs.isEmpty()) emptyList() else LibraryIndex(localSongs(), aliases()).use { it.findAll(songs) }
    }

    /**
     * How surely each of [songs] (Spotify's) is [song], a song from elsewhere (Deezer's popular
     * songs), by the library's own matching; null: not it.
     */
    suspend fun compare(song: LocalSong, songs: List<RemoteSong>): List<MatchConfidence?> =
        withContext(Dispatchers.Default) {
            if (songs.isEmpty()) {
                emptyList()
            } else {
                LibraryIndex(listOf(song), aliases()).use { index ->
                    index.findAll(songs).map { it?.confidence }
                }
            }
        }

    private suspend fun localSongs() = store.matchSongs().map {
        LocalSong(
            trackId = it.id,
            title = it.title.orEmpty(),
            artist = it.artist,
            albumArtist = it.albumArtist,
            album = it.album,
            durationMs = it.durationMs.coerceAtLeast(0).toULong(),
            isrcs = it.isrcs,
            format = it.format
        )
    }
}
