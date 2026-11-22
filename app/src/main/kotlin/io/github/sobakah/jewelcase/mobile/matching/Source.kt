package io.github.sobakah.jewelcase.mobile.matching

import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemRow

/** Where a playlist song plays from (DESIGN.md §5.4, §6.3). */
sealed interface Source {
    /** The library file [trackId]: a sure match, or the user's choice ([chosen]). */
    data class Library(val trackId: Long, val chosen: Boolean) : Source

    /** Probably [trackId]; streams until the user answers. */
    data class Likely(val trackId: Long) : Source

    /** Streams from Spotify; [pinned]: the user said so (*Always Stream From Spotify*, *Keep Streaming*). */
    data class Spotify(val pinned: Boolean) : Source

    /** No library copy, and Spotify can't play it (a local file in the Spotify app, or not in the country). */
    data class Unavailable(val pinned: Boolean) : Source

    val playsFromLibrary get() = this is Library

    companion object {
        /** The user's decision first, then the match; a decision for a file that's gone doesn't count. */
        fun of(row: PlaylistItemRow): Source {
            val streamable = !row.isLocal && row.isPlayable
            return when {
                row.decision == MatchDecisionEntity.LIBRARY && row.trackId != null -> Library(
                    row.trackId,
                    chosen = true
                )

                row.decision == MatchDecisionEntity.SPOTIFY -> if (streamable) Spotify(true) else Unavailable(true)

                row.decision == null && row.trackId != null && row.matchSure == true -> Library(
                    row.trackId,
                    chosen = false
                )

                row.decision == null && row.trackId != null -> Likely(row.trackId)

                streamable -> Spotify(false)

                else -> Unavailable(false)
            }
        }
    }
}
