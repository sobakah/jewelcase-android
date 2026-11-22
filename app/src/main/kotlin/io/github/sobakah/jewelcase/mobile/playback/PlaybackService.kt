package io.github.sobakah.jewelcase.mobile.playback

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.MainActivity
import io.github.sobakah.jewelcase.mobile.library.db.QueueEntryEntity
import io.github.sobakah.jewelcase.mobile.library.db.QueueStateEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Plays the queue in the background with one media session: the notification, lock screen,
 * Bluetooth buttons and Now Playing all see it (DESIGN.md §6). Phase 1: library songs through
 * ExoPlayer; phase 3 puts the mixed player in its place.
 */
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val container by lazy { (application as JewelcaseApplication).container }
    private val dao by lazy { container.library.dao }
    private var replayGainMode = ReplayGainMode.Auto
    private var saveQueueJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(listener)
        session = MediaSession.Builder(this, player)
            .setCallback(callback)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()
        scope.launch {
            container.settings.replayGain.collect {
                replayGainMode = it
                applyReplayGain()
            }
        }
        scope.launch { restoreQueue() }
        scope.launch {
            // Where it is, every few seconds while playing, so a restart comes back close.
            while (isActive) {
                delay(5_000)
                if (player.isPlaying) saveState()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiped away from the recent apps: keep playing if it plays, else stop. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            scope.launch { saveState() }
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.release()
        session = null
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    /** Songs come from the UI as IDs only; the files and tags come from the library. */
    private val callback = object : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> = scope.future { resolve(mediaItems.map { it.mediaId }) }

        /**
         * Playback resumption (the system's media controls after a restart): the kept queue. The
         * overload with `isForPlayback` is Media3's current one, still marked unstable.
         */
        @OptIn(UnstableApi::class)
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val (items, state) = loadQueue()
            MediaSession.MediaItemsWithStartPosition(
                items,
                state?.currentIndex?.coerceIn(0, (items.size - 1).coerceAtLeast(0)) ?: 0,
                state?.positionMs ?: 0
            )
        }
    }

    private suspend fun resolve(mediaIds: List<String>): List<MediaItem> {
        val parsed = mediaIds.mapNotNull(MediaIds::parse)
        val tracks = dao.tracksById(parsed.map { it.trackId }.distinct()).associateBy { it.id }
        return parsed.mapNotNull { p -> tracks[p.trackId]?.toMediaItem(p.origin) }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            applyReplayGain()
            scope.launch { saveState() }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                applyReplayGain()
                saveQueueSoon()
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            applyReplayGain()
            scope.launch { saveState() }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            scope.launch { saveState() }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) scope.launch { saveState() }
        }
    }

    /** Jewelcase's ReplayGain rules, as the player's volume for the current song. */
    private fun applyReplayGain() {
        val item = player.currentMediaItem ?: return
        val (track, album) = item.mediaMetadata.gains()
        val origins = (0 until player.mediaItemCount).map { MediaIds.parse(player.getMediaItemAt(it).mediaId)?.origin }
        val inOrder = MediaIds.albumInOrder(origins, player.shuffleModeEnabled)
        val gain = ReplayGain.gainDb(replayGainMode, inOrder, track, album)
        player.volume = ReplayGain.volume(gain)
        Log.d(
            TAG,
            "ReplayGain $replayGainMode, album in order: $inOrder, gain ${gain ?: "none"} dB → volume ${player.volume}"
        )
    }

    private fun saveQueueSoon() {
        saveQueueJob?.cancel()
        saveQueueJob = scope.launch {
            delay(500)
            val entries = (0 until player.mediaItemCount).mapNotNull { index ->
                MediaIds.parse(player.getMediaItemAt(index).mediaId)?.let {
                    QueueEntryEntity(index, "local", it.trackId, null, it.origin)
                }
            }
            dao.replaceQueue(entries)
            saveState()
        }
    }

    private suspend fun saveState() {
        if (player.mediaItemCount == 0) return
        dao.saveQueueState(
            QueueStateEntity(
                currentIndex = player.currentMediaItemIndex,
                positionMs = player.currentPosition,
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode
            )
        )
    }

    private companion object {
        const val TAG = "JcPlayback"
    }

    private suspend fun loadQueue(): Pair<List<MediaItem>, QueueStateEntity?> {
        val entries = dao.queueEntries().filter { it.kind == "local" && it.localTrackId != null }
        val items = resolve(entries.map { MediaIds.track(it.localTrackId!!, it.origin) })
        return items to dao.queueState()
    }

    /** At start: the last queue, paused where it was (Jewelcase's `restore-queue`). */
    private suspend fun restoreQueue() {
        if (!container.settings.restoreQueue.first() || player.mediaItemCount > 0) return
        val (items, state) = loadQueue()
        if (items.isEmpty() || player.mediaItemCount > 0) return
        val index = (state?.currentIndex ?: 0).coerceIn(0, items.size - 1)
        player.setMediaItems(items, index, state?.positionMs ?: 0)
        player.shuffleModeEnabled = state?.shuffle ?: false
        player.repeatMode = state?.repeatMode ?: Player.REPEAT_MODE_OFF
        player.playWhenReady = false
        player.prepare()
    }
}
