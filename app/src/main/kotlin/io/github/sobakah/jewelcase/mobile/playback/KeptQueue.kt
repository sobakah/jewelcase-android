package io.github.sobakah.jewelcase.mobile.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDao

/** The last queue as it comes back at start: the songs still there, and where it goes on. */
data class KeptQueue<T>(
    val items: List<T>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int
) {
    companion object {
        /**
         * From the [entries] as kept (null: the song's file is gone) and the place in them. With
         * the current song gone, the next one still there starts from its beginning (the last
         * one, when none follows).
         */
        fun <T : Any> of(
            entries: List<T?>,
            index: Int,
            positionMs: Long,
            shuffle: Boolean,
            repeatMode: Int
        ): KeptQueue<T> {
            val items = entries.filterNotNull()
            val before = entries.take(index).count { it != null }
            return KeptQueue(
                items,
                before.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
                if (entries.getOrNull(index) != null) positionMs else 0,
                shuffle,
                repeatMode
            )
        }
    }
}

/** The last queue as the service keeps it, with the library's songs that are still there. */
suspend fun LibraryDao.keptQueue(): KeptQueue<MixedQueue.Kept<MediaItem>> {
    val entries = queueEntries()
    val tracks = tracksById(entries.mapNotNull { it.localTrackId }.distinct()).associateBy { it.id }
    val items = entries.map { entry ->
        when (entry.kind) {
            "local" -> entry.localTrackId?.let(tracks::get)?.toMediaItem(entry.origin)

            "spotify" -> entry.spotifyUri?.let { uri ->
                streamMediaItem(
                    uri,
                    entry.title.orEmpty(),
                    entry.artists,
                    entry.album,
                    entry.durationMs ?: 0,
                    entry.imageUrl,
                    entry.origin
                )
            }

            else -> null
        }?.let { MixedQueue.Kept(it, entry.nextUp, entry.place) }
    }
    val state = queueState()
    return KeptQueue.of(
        items,
        state?.currentIndex ?: 0,
        state?.positionMs ?: 0,
        shuffle = state?.shuffle ?: false,
        repeatMode = state?.repeatMode ?: Player.REPEAT_MODE_OFF
    )
}
