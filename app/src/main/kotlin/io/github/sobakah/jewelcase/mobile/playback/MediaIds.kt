package io.github.sobakah.jewelcase.mobile.playback

/**
 * The queue's media IDs: "track:<id>" for a library song, "stream:<Spotify URI>" for a Spotify
 * song, with where it was started from after "@" ("album:<key>", "playlist:<id>", "search").
 * For library songs the UI sends only these and the service looks up the rest (the file, the
 * tags); Spotify songs come with their title, artists and image.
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

    fun stream(uri: String, origin: String?) = if (origin == null) "stream:$uri" else "stream:$uri@$origin"

    /** The Spotify URI of a stream's ID; `null` for a library song. */
    fun streamUri(mediaId: String): String? =
        mediaId.takeIf { it.startsWith("stream:") }?.removePrefix("stream:")?.substringBefore('@')?.ifEmpty { null }

    /** Where a song of either kind was started from. */
    fun origin(mediaId: String): String? = mediaId.substringAfter('@', "").ifEmpty { null }

    fun album(key: String) = "album:$key"

    /**
     * Whether the queue is one album in its order, for automatic ReplayGain: every entry from
     * the same album, nothing shuffled.
     */
    fun albumInOrder(origins: List<String?>, shuffled: Boolean): Boolean =
        !shuffled && origins.isNotEmpty() && origins.all { it != null && it.startsWith("album:") && it == origins[0] }
}
