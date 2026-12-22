package io.github.sobakah.jewelcase.mobile.playback

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import com.spotify.android.appremote.api.SpotifyAppRemote
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The play button of headphones or a car while the app isn't running (DESIGN.md §6): starts
 * [PlaybackService], which goes on where the queue stopped. Only when a song will play: Android
 * ends an app whose service was started this way and then stays silent.
 */
@OptIn(UnstableApi::class)
class PlayButtonReceiver : MediaButtonReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val container = (context.applicationContext as JewelcaseApplication).container
        // The queue is in the database, which can't be asked at once.
        val pending = goAsync()
        container.scope.launch {
            try {
                val goesOn = container.settings.restoreQueue.first() &&
                    container.library.dao.keptQueue().goesOn(SpotifyAppRemote.isSpotifyInstalled(context))
                if (goesOn) {
                    handleIntentAndMaybeStartTheService(context, intent)
                } else {
                    Log.i("JcPlayback", "play button: nothing to go on with")
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Whether Play on this queue plays something: it has a song, a Spotify one only with its app. */
fun KeptQueue<MixedQueue.Kept<MediaItem>>.goesOn(spotifyInstalled: Boolean): Boolean {
    val current = items.getOrNull(index)?.item ?: return false
    return MediaIds.streamUri(current.mediaId) == null || spotifyInstalled
}
