package io.github.sobakah.jewelcase.mobile.spotify

import android.util.Log
import io.github.sobakah.jewelcase.mobile.library.LocalPlaylists
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * *Remove from Spotify…* (DESIGN.md §5.5, stage 3; Jewelcase's): one's own playlist is deleted,
 * someone else's unfollowed (`DELETE /me/library`); its changes waiting go, a linked playlist on
 * the phone stays (unlinked), and a Spotify playlist can stay as a local copy. Spotify's list may
 * still name it for a while: the playlists sync passes over it for 10 minutes.
 */
class SpotifyRemoval(
    private val api: SpotifyApi,
    private val dao: SpotifyDao,
    private val edits: SpotifyEdits,
    private val sync: SpotifySync,
    private val local: LocalPlaylists
) {
    enum class Result { Removed, ConnectAgain, Failed }

    suspend fun remove(spotifyId: String, keepAsLocal: Boolean): Result = withContext(Dispatchers.IO) {
        val playlist = dao.playlistNow(spotifyId)
        try {
            api.removeFromLibrary(spotifyId)
        } catch (e: SpotifyException.Status) {
            Log.w(TAG, "not removed: $e")
            // An older login without user-library-modify.
            return@withContext if (e.status == 403) Result.ConnectAgain else Result.Failed
        } catch (e: IOException) {
            Log.w(TAG, "not removed: $e")
            return@withContext Result.Failed
        }
        // Gone on Spotify now: what follows here finishes, also when the page was left.
        withContext(NonCancellable) { afterRemoval(spotifyId, playlist, keepAsLocal) }
        Result.Removed
    }

    private suspend fun afterRemoval(spotifyId: String, playlist: SpotifyPlaylistEntity?, keepAsLocal: Boolean) {
        edits.forget(spotifyId)
        sync.removedJustNow(spotifyId)
        val linked = local.dao.linked().firstOrNull { it.spotifyId == spotifyId }
        if (linked != null) {
            local.dao.setLink(linked.id, null, null)
        } else if (keepAsLocal && playlist != null) {
            val songs = dao.itemsNow(spotifyId).filter { !it.isLocal }
                .map { QueueSong.Stream(it.uri, it.title, it.artists, it.album, it.durationMs, it.imageUrl) }
            local.create(playlist.name, songs)
        }
        dao.deletePlaylists(listOf(spotifyId))
    }

    private companion object {
        const val TAG = "JcSpotify"
    }
}
