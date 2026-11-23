package io.github.sobakah.jewelcase.mobile.playback

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** ExoPlayer as the queue's library side: the current file and the next one, nothing else. */
class ExoLocal(private val exo: ExoPlayer) : LocalSide<MediaItem> {
    lateinit var queue: MixedQueue<MediaItem>

    init {
        exo.addListener(
            object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) queue.localAdvanced()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) queue.localEnded()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (!playWhenReady &&
                        (
                            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                            )
                    ) {
                        queue.localPaused()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    queue.localFailed(error.message ?: error.errorCodeName)
                }
            }
        )
    }

    override fun load(current: MediaItem, positionMs: Long, play: Boolean, next: MediaItem?) {
        exo.setMediaItems(listOfNotNull(current, next), 0, positionMs)
        exo.playWhenReady = play
        exo.prepare()
    }

    override fun setNext(next: MediaItem?) {
        // What played before goes, and what follows is replaced.
        val current = exo.currentMediaItemIndex
        if (current > 0) exo.removeMediaItems(0, current)
        if (exo.mediaItemCount > 1) exo.removeMediaItems(1, exo.mediaItemCount)
        next?.let(exo::addMediaItem)
    }

    override fun play() = exo.play()

    override fun pause() = exo.pause()

    override fun seekTo(positionMs: Long) = exo.seekTo(positionMs)

    override fun stop() {
        exo.stop()
        exo.clearMediaItems()
    }

    override val positionMs: Long get() = exo.currentPosition
}

/**
 * The session's player (DESIGN.md §6.1): a Media3 player over [MixedQueue], so the
 * notification, lock screen, Bluetooth buttons and the app's screens see one queue whether a
 * file or Spotify plays. What Spotify reports goes to [queue] (`spotifyState`, `spotifyFailed`).
 * `SimpleBasePlayer` is `@UnstableApi` in Media3 1.11.
 */
@OptIn(UnstableApi::class)
class MixedPlayer(private val exo: ExoPlayer, spotify: SpotifySide, log: (String) -> Unit) :
    SimpleBasePlayer(Looper.getMainLooper()) {
    private val local = ExoLocal(exo)
    val queue = MixedQueue(
        local,
        spotify,
        streamUri = { MediaIds.streamUri(it.mediaId) },
        durationOf = { it.mediaMetadata.durationMs ?: 0 },
        clock = SystemClock::elapsedRealtime,
        schedule = { delayMs, block -> Handler(Looper.getMainLooper()).postDelayed(block, delayMs) },
        log = log
    )

    init {
        local.queue = queue
        queue.onChange = ::invalidateState
        // The file's own tags and embedded picture, once ExoPlayer has read them.
        exo.addListener(
            object : Player.Listener {
                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = invalidateState()
            }
        )
    }

    /** The library song's volume (ReplayGain); Spotify songs keep Spotify's. */
    var localVolume: Float
        get() = exo.volume
        set(value) {
            exo.volume = value
        }

    /** The saved queue at start, in its order, paused. */
    fun restore(items: List<MediaItem>, index: Int, positionMs: Long, shuffle: Boolean, repeatMode: Int) {
        queue.restore(items, index, positionMs, shuffle, repeatMode)
        queue.prepare()
    }

    /** Queue items with their entry's identity and part (Next Up) in their extras, made once each. */
    private val taggedItems = HashMap<Long, MediaItem>()

    private fun tagged(entry: MixedQueue.Entry<MediaItem>): MediaItem {
        if (taggedItems.size > queue.items.size * 2 + 64) {
            val live = queue.items.mapTo(HashSet()) { it.uid }
            taggedItems.keys.retainAll(live)
        }
        return taggedItems.getOrPut(entry.uid) {
            val metadata = entry.item.mediaMetadata
            val extras = Bundle(metadata.extras ?: Bundle.EMPTY).apply {
                putLong(Extras.QUEUE_UID, entry.uid)
                putBoolean(Extras.NEXT_UP, entry.user)
            }
            entry.item.buildUpon().setMediaMetadata(metadata.buildUpon().setExtras(extras).build()).build()
        }
    }

    override fun getState(): State {
        val playlist = queue.items.mapIndexed { i, entry ->
            val item = entry.item
            val metadata = if (i == queue.index && !queue.currentIsStream &&
                exo.currentMediaItem?.mediaId == item.mediaId
            ) {
                exo.mediaMetadata
            } else {
                item.mediaMetadata
            }
            MediaItemData.Builder(entry.uid)
                .setMediaItem(tagged(entry))
                .setMediaMetadata(metadata)
                .setDurationUs(Util.msToUs(item.mediaMetadata.durationMs ?: 0).takeIf { it > 0 } ?: C.TIME_UNSET)
                .setIsSeekable(true)
                .build()
        }
        val state = State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlaylist(playlist)
            .setPlayWhenReady(queue.playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setShuffleModeEnabled(queue.shuffled)
            .setRepeatMode(queue.repeatMode)
        val error = queue.error
        state.setPlaybackState(
            if (error != null) {
                Player.STATE_IDLE
            } else {
                when (queue.phase) {
                    MixedQueue.Phase.Idle -> Player.STATE_IDLE
                    MixedQueue.Phase.Buffering -> Player.STATE_BUFFERING
                    MixedQueue.Phase.Ready -> Player.STATE_READY
                    MixedQueue.Phase.Ended -> Player.STATE_ENDED
                }
            }
        )
        if (error !=
            null
        ) {
            state.setPlayerError(PlaybackException(error, null, PlaybackException.ERROR_CODE_REMOTE_ERROR))
        }
        if (queue.index >= 0) {
            state.setCurrentMediaItemIndex(queue.index)
            state.setContentPositionMs { queue.positionMs() }
        }
        if (queue.autoAdvanced) {
            queue.autoAdvanced = false
            state.setPositionDiscontinuity(Player.DISCONTINUITY_REASON_AUTO_TRANSITION, 0)
        }
        return state.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = done { queue.setPlayWhenReady(playWhenReady) }

    override fun handlePrepare() = done { queue.prepare() }

    override fun handleStop() = done { queue.stop() }

    override fun handleRelease() = done { queue.release() }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) = done {
        queue.setItems(
            mediaItems,
            if (startIndex == C.INDEX_UNSET) 0 else startIndex,
            if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs
        )
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>) = done { queue.add(index, mediaItems) }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int) = done { queue.remove(fromIndex, toIndex) }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) =
        done { queue.move(fromIndex, toIndex, newIndex) }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done {
        queue.seek(
            if (mediaItemIndex == C.INDEX_UNSET) queue.index else mediaItemIndex,
            if (positionMs == C.TIME_UNSET) 0 else positionMs
        )
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean) = done {
        queue.setShuffle(shuffleModeEnabled)
    }

    override fun handleSetRepeatMode(repeatMode: Int) = done { queue.setRepeat(repeatMode) }

    private inline fun done(block: () -> Unit): ListenableFuture<*> {
        block()
        return Futures.immediateVoidFuture()
    }

    private companion object {
        val COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_STOP,
                Player.COMMAND_RELEASE,
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SET_SHUFFLE_MODE,
                Player.COMMAND_SET_REPEAT_MODE,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_CHANGE_MEDIA_ITEMS
            )
            .build()
    }
}
