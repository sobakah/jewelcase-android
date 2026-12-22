package io.github.sobakah.jewelcase.mobile.playback

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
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
import io.github.sobakah.jewelcase.mobile.plainMessage

/**
 * ExoPlayer as the queue's library side: the current file and the next one, nothing else. With a
 * second player ([fader]) songs can crossfade ([Crossfade]): the next song isn't lined up but
 * started on the other player near the end, the two fading with an equal-power curve, each at
 * its own ReplayGain volume; the queue follows the new song when the fade starts, the fading
 * player's events are ignored, and any transport action ends the fade (Jewelcase's rules).
 * Audio focus goes with the song: only the playing player holds it.
 */
class ExoLocal(
    first: ExoPlayer,
    private val fader: ExoPlayer? = null,
    private val attributes: AudioAttributes = MUSIC,
    /** What the user reads when a file can't be played. */
    private val words: (PlaybackException) -> String = ::plainMessage,
    private val log: (String) -> Unit = {}
) : LocalSide<MediaItem> {
    lateinit var queue: MixedQueue<MediaItem>

    /** How long the change from one song to the next fades (ms; 0: gapless); the service's rules. */
    var crossfadeFor: (MediaItem, MediaItem) -> Long = { _, _ -> 0 }

    /** The player of the current song. */
    var active: ExoPlayer = first
        private set

    /** The player changed (a crossfade started): its metadata is the current song's now. */
    var onActiveChanged: () -> Unit = {}

    private val players = listOfNotNull(first, fader)
    private val handler = Handler(Looper.getMainLooper())

    /** The next song, to fade in near the end, and over how long. */
    private var pending: MediaItem? = null
    private var pendingFadeMs = 0L

    /** The song fading out, its volume, and the fade. */
    private var fading: ExoPlayer? = null
    private var fadingGain = 1f
    private var fadeStart = 0L
    private var fadeLength = 0L

    /** The current song's volume (ReplayGain). */
    private var gain = 1f

    init {
        players.forEach { it.addListener(listenerFor(it)) }
    }

    private fun listenerFor(player: ExoPlayer) = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (player === active && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) queue.localAdvanced()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (player === active && playbackState == Player.STATE_ENDED) queue.localEnded()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (player === active && !playWhenReady &&
                (
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                    )
            ) {
                endFade()
                queue.localPaused()
            }
        }

        /** Another app sounds for a moment (a call): the song fading out has no focus of its own to lose. */
        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (player === active && playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) endFade()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (player === active) watch()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (player === active) queue.localFailed(words(error)) else endFade()
        }
    }

    /** The current song's volume (ReplayGain); during a fade it's where the fade ends. */
    var volume: Float
        get() = gain
        set(value) {
            gain = value
            if (fading == null) active.volume = value
        }

    override fun load(current: MediaItem, positionMs: Long, play: Boolean, next: MediaItem?) {
        endFade()
        val fade = fadeFor(current, next)
        pending = next.takeIf { fade > 0 }
        pendingFadeMs = fade
        active.setMediaItems(listOfNotNull(current, next.takeIf { fade == 0L }), 0, positionMs)
        active.playWhenReady = play
        active.prepare()
        watch()
    }

    override fun setNext(next: MediaItem?) {
        // What played before goes, and what follows is replaced.
        val current = active.currentMediaItemIndex
        if (current > 0) active.removeMediaItems(0, current)
        if (active.mediaItemCount > 1) active.removeMediaItems(1, active.mediaItemCount)
        val fade = active.currentMediaItem?.let { fadeFor(it, next) } ?: 0
        pending = next.takeIf { fade > 0 }
        pendingFadeMs = fade
        if (fade == 0L) next?.let(active::addMediaItem)
        watch()
    }

    private fun fadeFor(current: MediaItem, next: MediaItem?): Long =
        if (fader == null || next == null) 0 else crossfadeFor(current, next)

    override fun play() = active.play()

    override fun pause() {
        endFade()
        active.pause()
    }

    override fun seekTo(positionMs: Long) {
        endFade()
        active.seekTo(positionMs)
        watch()
    }

    override fun stop() {
        endFade()
        pending = null
        active.stop()
        active.clearMediaItems()
    }

    override val positionMs: Long get() = active.currentPosition

    /** Near the end of the current song, the pending one fades in. */
    private val check = Runnable {
        val next = pending ?: return@Runnable
        val duration = active.duration
        val left = duration - active.currentPosition
        when {
            !active.isPlaying || duration == C.TIME_UNSET -> watch()
            left > pendingFadeMs -> watch(left - pendingFadeMs)
            else -> startFade(next, left.coerceIn(MIN_FADE_MS, pendingFadeMs))
        }
    }

    /**
     * Checks again when the fade is due ([dueInMs] from now, when known), not all through the
     * song; within [WATCH_MS] all the same, should the song's end move.
     */
    private fun watch(dueInMs: Long = SOON_MS) {
        handler.removeCallbacks(check)
        if (pending != null && active.isPlaying) {
            handler.postDelayed(check, dueInMs.coerceIn(SOON_MS, WATCH_MS))
        }
    }

    private fun startFade(next: MediaItem, lengthMs: Long) {
        val old = active
        val new = players.first { it !== old }
        pending = null
        // Audio focus goes with the song: the old player lets go of it before the new one asks.
        old.setAudioAttributes(attributes, false)
        new.setAudioAttributes(attributes, true)
        new.volume = 0f
        new.setMediaItem(next)
        new.playWhenReady = true
        new.prepare()
        log("crossfade over $lengthMs ms")
        fading = old
        fadingGain = gain
        fadeStart = SystemClock.elapsedRealtime()
        fadeLength = lengthMs
        active = new
        onActiveChanged()
        // The queue follows the new song (and lines up the one after it here).
        queue.localAdvanced()
        handler.post(step)
    }

    private val step = object : Runnable {
        override fun run() {
            val old = fading ?: return
            val t = ((SystemClock.elapsedRealtime() - fadeStart).toFloat() / fadeLength).coerceIn(0f, 1f)
            val (out, into) = Crossfade.levels(t)
            old.volume = fadingGain * out
            active.volume = gain * into
            if (t >= 1f) endFade() else handler.postDelayed(this, STEP_MS)
        }
    }

    /** The fade ends at once: the old song stops, the new one plays at its volume. */
    private fun endFade() {
        handler.removeCallbacks(step)
        val old = fading ?: return
        fading = null
        old.stop()
        old.clearMediaItems()
        active.volume = gain
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        val MUSIC: AudioAttributes =
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        private const val SOON_MS = 200L
        private const val WATCH_MS = 5_000L
        private const val STEP_MS = 40L
        private const val MIN_FADE_MS = 500L
    }
}

/**
 * The session's player (DESIGN.md §6.1): a Media3 player over [MixedQueue], so the
 * notification, lock screen, Bluetooth buttons and the app's screens see one queue whether a
 * file or Spotify plays. What Spotify reports goes to [queue] (`spotifyState`, `spotifyFailed`).
 * `SimpleBasePlayer` is `@UnstableApi` in Media3 1.11.
 */
@OptIn(UnstableApi::class)
class MixedPlayer(
    exo: ExoPlayer,
    spotify: SpotifySide,
    /** A second player for crossfades (none: always gapless). */
    fader: ExoPlayer? = null,
    /** What the user reads when a file can't be played. */
    words: (PlaybackException) -> String = ::plainMessage,
    log: (String) -> Unit
) : SimpleBasePlayer(Looper.getMainLooper()) {
    val local = ExoLocal(exo, fader, words = words, log = log)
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
        listOfNotNull(exo, fader).forEach { player ->
            player.addListener(
                object : Player.Listener {
                    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                        if (player === local.active) invalidateState()
                    }
                }
            )
        }
        local.onActiveChanged = ::invalidateState
    }

    /** The library song's volume (ReplayGain); Spotify songs keep Spotify's. */
    var localVolume: Float
        get() = local.volume
        set(value) {
            local.volume = value
        }

    /**
     * Whether the queue is one album in its order. Asked of the queue itself: while a new one is
     * being set, Media3's own list is still the old one.
     */
    val albumInOrder: Boolean
        get() = MediaIds.albumInOrder(
            queue.items.map { MediaIds.parse(it.item.mediaId)?.origin },
            queue.shuffled
        )

    /** The saved queue at start, in its order, paused. */
    fun restore(kept: KeptQueue<MixedQueue.Kept<MediaItem>>) {
        queue.restore(kept.items, kept.index, kept.positionMs, kept.shuffle, kept.repeatMode)
        queue.prepare()
    }

    /**
     * The queue's entries as the session has them, their identity and part (Next Up) in their
     * extras. Made once each: the state is asked for at every change, for the whole queue.
     */
    private val entryData = HashMap<Long, MediaItemData>()

    private fun data(entry: MixedQueue.Entry<MediaItem>): MediaItemData {
        if (entryData.size > queue.items.size * 2 + 64) {
            val live = queue.items.mapTo(HashSet()) { it.uid }
            entryData.keys.retainAll(live)
        }
        return entryData.getOrPut(entry.uid) {
            val metadata = entry.item.mediaMetadata
            val extras = Bundle(metadata.extras ?: Bundle.EMPTY).apply {
                putLong(Extras.QUEUE_UID, entry.uid)
                putBoolean(Extras.NEXT_UP, entry.user)
            }
            val item = entry.item.buildUpon().setMediaMetadata(metadata.buildUpon().setExtras(extras).build()).build()
            MediaItemData.Builder(entry.uid)
                .setMediaItem(item)
                .setMediaMetadata(metadata)
                .setDurationUs(Util.msToUs(metadata.durationMs ?: 0).takeIf { it > 0 } ?: C.TIME_UNSET)
                .setIsSeekable(true)
                .build()
        }
    }

    override fun getState(): State {
        val playlist = queue.items.mapIndexed { i, entry ->
            val data = data(entry)
            // The file's own tags and picture, once they are read.
            if (i == queue.index && !queue.currentIsStream &&
                local.active.currentMediaItem?.mediaId == entry.item.mediaId
            ) {
                data.buildUpon().setMediaMetadata(local.active.mediaMetadata).build()
            } else {
                data
            }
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

    override fun handleRelease() = done {
        queue.release()
        local.release()
    }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) = done {
        // The queue as it is, set once more (PlaybackService's onPlaybackResumption): it keeps
        // its order and parts, which new songs wouldn't have.
        if (mediaItems.isNotEmpty() && mediaItems.map { it.queueUid } == queue.items.map { it.uid }) {
            return@done queue.seek(startIndex, startPositionMs)
        }
        queue.setItems(
            mediaItems,
            if (startIndex == C.INDEX_UNSET) 0 else startIndex,
            if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs
        )
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>) = done {
        queue.add(index, mediaItems, user = mediaItems.none { it.isMarked(Extras.CONTINUES) })
    }

    override fun handleReplaceMediaItems(
        fromIndex: Int,
        toIndex: Int,
        mediaItems: List<MediaItem>
    ): ListenableFuture<*> {
        // Looking the song up takes a moment, in which the queue may have moved on.
        val instead = mediaItems.singleOrNull()?.takeIf { it.isMarked(Extras.INSTEAD) }
        val current = fromIndex == queue.index && toIndex == fromIndex + 1
        return when {
            instead != null -> done { queue.replaceCurrent(instead) }

            // The song's file is gone: the current one stays.
            current && mediaItems.isEmpty() -> done { }

            else -> super.handleReplaceMediaItems(fromIndex, toIndex, mediaItems)
        }
    }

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
