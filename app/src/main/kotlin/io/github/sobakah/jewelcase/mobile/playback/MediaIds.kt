package io.github.sobakah.jewelcase.mobile.playback

/**
 * The queue's media IDs: "track:<id>", with where it was started from after "@" ("album:<key>",
 * "songs"). The UI sends only these; the service looks up the rest (the file, the tags).
 */
object MediaIds {
    data class Parsed(val trackId: Long, val origin: String?)

    fun track(trackId: Long, origin: String?) = if (origin == null) "track:$trackId" else "track:$trackId@$origin"

    fun parse(mediaId: String): Parsed? {
        if (!mediaId.startsWith("track:")) return null
        val rest = mediaId.removePrefix("track:")
        val id = rest.substringBefore('@').toLongOrNull() ?: return null
        val origin = rest.substringAfter('@', "").ifEmpty { null }
        return Parsed(id, origin)
    }

    fun album(key: String) = "album:$key"

    /**
     * Whether the queue is one album in its order, for automatic ReplayGain: every entry from
     * the same album, nothing shuffled.
     */
    fun albumInOrder(origins: List<String?>, shuffled: Boolean): Boolean =
        !shuffled && origins.isNotEmpty() && origins.all { it != null && it.startsWith("album:") && it == origins[0] }
}
