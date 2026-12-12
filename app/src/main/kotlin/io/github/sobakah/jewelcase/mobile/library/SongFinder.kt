package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import kotlin.math.abs

/** Where [findSong] looks: the library, or the sync's store. */
interface SongFinder {
    suspend fun trackByPath(path: String): TrackEntity?
    suspend fun tracksByIsrc(isrc: String): List<TrackEntity>
    suspend fun tracksNamed(title: String, artist: String): List<TrackEntity>
}

/**
 * The library's file for a song kept elsewhere: by its path, else its ISRC, else title, artist and
 * length (docs/SYNC.md; Jewelcase's `find_track`). Only when a single file fits.
 */
suspend fun SongFinder.findSong(
    path: String?,
    isrc: String?,
    title: String?,
    artist: String?,
    durationMs: Long?
): TrackEntity? {
    path?.let { trackByPath(it) }?.let { return it }
    isrc?.let { tracksByIsrc(it.uppercase()) }?.singleOrNull()?.let { return it }
    if (title == null || artist == null) return null
    return tracksNamed(title, artist)
        .filter { t -> durationMs == null || abs(t.durationMs - durationMs) <= SAME_LENGTH_MS }
        .singleOrNull()
}

/** A song with this close a length is the same (docs/SYNC.md). */
private const val SAME_LENGTH_MS = 3_000L
