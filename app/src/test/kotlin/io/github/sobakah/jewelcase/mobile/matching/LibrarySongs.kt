package io.github.sobakah.jewelcase.mobile.matching

import io.github.sobakah.jewelcase.mobile.library.db.MatchSongRow
import io.github.sobakah.jewelcase.mobile.library.db.RemoteSongRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyMatchEntity

/** The library's [songs] to match with, for tests that don't look at the matches stored. */
class LibrarySongs(private val songs: List<MatchSongRow> = emptyList()) : MatchStore {
    override suspend fun matchSongs() = songs

    override suspend fun remoteSongs() = emptyList<RemoteSongRow>()

    override suspend fun replaceMatches(matches: List<SpotifyMatchEntity>) = Unit
}
