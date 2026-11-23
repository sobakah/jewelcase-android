package io.github.sobakah.jewelcase.mobile.playback

import androidx.media3.common.MediaItem
import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The listening statistics' log (Jewelcase's `record_history` and `log_play`, CONCEPT.md §6.3):
 * a song left after playing half of it, or 30 s, counts, with how far it played (at most its
 * length). What played is copied in: a library song's tags, a Spotify song's title, artists,
 * album and image. Only with *Listening Statistics* on; nothing leaves the phone.
 */
class PlayLog(
    private val scope: CoroutineScope,
    private val enabled: suspend () -> Boolean,
    private val track: suspend (Long) -> TrackEntity?,
    private val save: suspend (PlayLogEntity) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** MixedQueue's `onLeft`. */
    fun left(item: MediaItem, playedMs: Long) {
        val at = clock() / 1000
        scope.launch {
            if (!enabled()) return@launch
            entry(item, playedMs, at)?.let { save(it) }
        }
    }

    private suspend fun entry(item: MediaItem, playedMs: Long, at: Long): PlayLogEntity? {
        val metadata = item.mediaMetadata
        val uri = MediaIds.streamUri(item.mediaId)
        if (uri != null) {
            val duration = metadata.durationMs ?: 0
            if (!counts(playedMs, duration)) return null
            val artists = metadata.extras?.getStringArrayList(Extras.ARTISTS).orEmpty()
            return PlayLogEntity(
                played = at,
                msPlayed = msPlayed(playedMs, duration),
                durationMs = duration,
                trackId = null,
                spotifyUri = uri,
                title = metadata.title?.toString().orEmpty(),
                artist = artists.joinToString(", ").ifEmpty { metadata.artist?.toString() },
                album = metadata.albumTitle?.toString(),
                albumArtist = artists.firstOrNull(),
                genre = null,
                imageUrl = metadata.extras?.getString(Extras.IMAGE_URL)
            )
        }
        val id = MediaIds.parse(item.mediaId)?.trackId ?: return null
        val song = track(id) ?: return null
        if (!counts(playedMs, song.durationMs)) return null
        return PlayLogEntity(
            played = at,
            msPlayed = msPlayed(playedMs, song.durationMs),
            durationMs = song.durationMs,
            trackId = id,
            spotifyUri = null,
            title = song.title ?: song.relativePath.substringAfterLast('/'),
            artist = song.artist,
            album = song.album,
            albumArtist = song.albumArtist,
            genre = song.genres.firstOrNull(),
            imageUrl = null
        )
    }

    companion object {
        /** A song counts as played after half of it, or this long (Jewelcase's `HISTORY_MIN_MS`). */
        const val MIN_MS = 30_000L

        fun counts(playedMs: Long, durationMs: Long) = playedMs > 0 && playedMs >= minOf(durationMs / 2, MIN_MS)

        fun msPlayed(playedMs: Long, durationMs: Long) = if (durationMs > 0) minOf(playedMs, durationMs) else playedMs
    }
}
