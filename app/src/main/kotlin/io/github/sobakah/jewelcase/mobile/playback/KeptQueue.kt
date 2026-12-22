package io.github.sobakah.jewelcase.mobile.playback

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
