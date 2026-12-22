package io.github.sobakah.jewelcase.mobile.playback

import android.os.Bundle
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.sobakah.jewelcase.mobile.library.db.TrackEntity
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyImages

/** What the queue keeps of a song in [MediaMetadata.extras]. */
object Extras {
    const val COVER_KEY = "coverKey"
    const val GAIN_TRACK = "gainTrack"
    const val GAIN_ALBUM = "gainAlbum"

    /** A Spotify song's image (https). */
    const val IMAGE_URL = "imageUrl"

    /** A Spotify song's artists, one per entry (the metadata's artist joins them). */
    const val ARTISTS = "artists"

    /** A queue entry's identity, the same while it stays in the queue (MixedQueue's uid). */
    const val QUEUE_UID = "queueUid"

    /** Added with Play Next or Add to Queue: the Next Up block. */
    const val NEXT_UP = "nextUp"

    /** Sent with songs that continue the queue at its end, outside the Next Up block. */
    const val CONTINUES = "continues"

    /** Sent with a song that takes the current one's place, whichever that is by then. */
    const val INSTEAD = "instead"
}

/** The queue entry this is, for a song taken from the player ([Extras.QUEUE_UID]). */
val MediaItem.queueUid: Long?
    get() = mediaMetadata.extras?.getLong(Extras.QUEUE_UID, -1L)?.takeIf { it >= 0 }

/** Marked with [key] for the player: [Extras.CONTINUES] or [Extras.INSTEAD]. */
fun MediaItem.marked(key: String): MediaItem {
    val extras = Bundle(mediaMetadata.extras ?: Bundle.EMPTY).apply { putBoolean(key, true) }
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

fun MediaItem.isMarked(key: String): Boolean = mediaMetadata.extras?.getBoolean(key) == true

/** A library song as the player plays it (the file through its document URI). */
fun TrackEntity.toMediaItem(origin: String?): MediaItem {
    val extras = Bundle().apply {
        coverKey?.let { putString(Extras.COVER_KEY, it) }
        gainTrackDb?.let { putDouble(Extras.GAIN_TRACK, it) }
        gainAlbumDb?.let { putDouble(Extras.GAIN_ALBUM, it) }
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title ?: relativePath.substringAfterLast('/').substringBeforeLast('.'))
        .setArtist(artist)
        .setAlbumTitle(album)
        .setAlbumArtist(albumArtist)
        .setTrackNumber(number)
        .setDiscNumber(disc)
        .setDurationMs(durationMs)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        // A cover.jpg document; embedded pictures come from the file itself.
        .apply { coverKey?.takeIf { it.startsWith("f:") }?.let { setArtworkUri(it.removePrefix("f:").toUri()) } }
        .build()
    return MediaItem.Builder()
        .setMediaId(MediaIds.track(id, origin))
        .setUri(documentUri)
        .setMediaMetadata(metadata)
        .build()
}

/** A Spotify song as the queue holds it: no URI, App Remote plays it by its Spotify URI. */
fun streamMediaItem(
    uri: String,
    title: String,
    artists: List<String>,
    album: String?,
    durationMs: Long,
    imageUrl: String?,
    origin: String?
): MediaItem {
    val extras = Bundle().apply {
        imageUrl?.let { putString(Extras.IMAGE_URL, it) }
        putStringArrayList(Extras.ARTISTS, ArrayList(artists))
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artists.joinToString(", ").ifEmpty { null })
        .setAlbumTitle(album)
        .setDurationMs(durationMs)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        .apply { (SpotifyImages.large(imageUrl) ?: imageUrl)?.let { setArtworkUri(it.toUri()) } }
        .build()
    return MediaItem.Builder().setMediaId(MediaIds.stream(uri, origin)).setMediaMetadata(metadata).build()
}

/** The gains of a queued song, from its extras. */
fun MediaMetadata.gains(): Pair<Double?, Double?> {
    val extras = extras ?: bundleOf()
    val track = if (extras.containsKey(Extras.GAIN_TRACK)) extras.getDouble(Extras.GAIN_TRACK) else null
    val album = if (extras.containsKey(Extras.GAIN_ALBUM)) extras.getDouble(Extras.GAIN_ALBUM) else null
    return track to album
}
