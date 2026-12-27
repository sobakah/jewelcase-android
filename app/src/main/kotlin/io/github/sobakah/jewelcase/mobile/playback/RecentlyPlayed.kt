package io.github.sobakah.jewelcase.mobile.playback

import androidx.media3.common.MediaItem
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDao
import io.github.sobakah.jewelcase.mobile.library.db.RecentlyPlayedRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The songs played lately, oldest first, as the queue shows them; without those whose file is
 * gone. A song's `uid` is its place in the history, not in the queue.
 */
fun LibraryDao.recentlyPlayedSongs(): Flow<List<PlayerConnection.Song>> = recentlyPlayed().map { rows ->
    rows.mapNotNull { row -> row.toMediaItem()?.toSong(index = -1)?.copy(uid = row.played.id) }
}

private fun RecentlyPlayedRow.toMediaItem(): MediaItem? {
    val uri = played.spotifyUri ?: return track?.toMediaItem(origin = null)
    return streamMediaItem(
        uri,
        played.title.orEmpty(),
        played.artists,
        played.album,
        played.durationMs ?: 0,
        played.imageUrl,
        origin = null
    )
}

/** An entry of the player's list as the screens show it. */
internal fun MediaItem.toSong(index: Int): PlayerConnection.Song {
    val metadata = mediaMetadata
    return PlayerConnection.Song(
        index = index,
        mediaId = mediaId,
        title = metadata.title?.toString().orEmpty(),
        artist = metadata.artist?.toString(),
        album = metadata.albumTitle?.toString(),
        coverKey = metadata.extras?.getString(Extras.COVER_KEY),
        durationMs = metadata.durationMs ?: 0,
        artists = metadata.extras?.getStringArrayList(Extras.ARTISTS).orEmpty(),
        imageUrl = metadata.extras?.getString(Extras.IMAGE_URL),
        isStream = MediaIds.streamUri(mediaId) != null,
        uid = queueUid ?: index.toLong(),
        nextUp = metadata.extras?.getBoolean(Extras.NEXT_UP) == true
    )
}
