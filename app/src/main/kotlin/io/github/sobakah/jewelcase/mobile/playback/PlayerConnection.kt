package io.github.sobakah.jewelcase.mobile.playback

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.sobakah.jewelcase.mobile.ui.components.FrameGrid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A song for the queue: a library file by its ID, or a Spotify song with what the player shows of it. */
sealed interface QueueSong {
    data class Library(val trackId: Long) : QueueSong

    data class Stream(
        val uri: String,
        val title: String,
        val artists: List<String>,
        val album: String?,
        val durationMs: Long,
        val imageUrl: String?
    ) : QueueSong
}

/**
 * The screens' side of playback: a [MediaController] on [PlaybackService] while the app is
 * visible, its state as a [StateFlow], and the commands. Library songs go as IDs only (the
 * service finds the files); Spotify songs with their details. [status] is what the service
 * adds (DESIGN.md §6.1): *Playing in Spotify*, the Connect device.
 */
class PlayerConnection(
    private val context: Context,
    private val scope: CoroutineScope,
    private val status: StateFlow<PlaybackStatus>
) {

    data class Song(
        /** Its index in the player's queue (the play order). */
        val index: Int,
        /** "track:<id>@…" or "stream:<uri>@…" ([MediaIds]). */
        val mediaId: String,
        val title: String,
        val artist: String?,
        val album: String?,
        val coverKey: String?,
        val durationMs: Long,
        /** A Spotify song's artists one by one: a name can have a comma ("Tyler, The Creator"). */
        val artists: List<String> = emptyList(),
        /** A Spotify song's image; library songs have [coverKey]. */
        val imageUrl: String? = null,
        val isStream: Boolean = false,
        /** The same while the song stays in the queue (moves included); for the sheet's rows. */
        val uid: Long = index.toLong(),
        /** Added with Play Next or Add to Queue (the Next Up block). */
        val nextUp: Boolean = false
    )

    data class State(
        /** In play order: the current song first among what's left, then what comes next. */
        val queue: List<Song> = emptyList(),
        val current: Song? = null,
        /** The queue had songs since the app connected and has none now; false while a kept one may still come. */
        val emptied: Boolean = false,
        val upNext: List<Song> = emptyList(),
        val isPlaying: Boolean = false,
        val playWhenReady: Boolean = false,
        /** What the play/pause button shows ([PlayButton]). */
        val showsPause: Boolean = false,
        /** Play is on, but Spotify hasn't the song playing yet (it's starting, or has no connection). */
        val waiting: Boolean = false,
        val durationMs: Long = 0,
        val shuffle: Boolean = false,
        val repeatMode: Int = Player.REPEAT_MODE_OFF,
        /** Why it stopped (App Remote couldn't connect, a file unreadable); Play tries again. */
        val error: String? = null,
        val status: PlaybackStatus = PlaybackStatus()
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _position = MutableStateFlow(0L)

    /**
     * Where the song is, every 100 ms while playing. Apart from [state], so that only what
     * shows it (the progress line, the seek bar, the lyrics) follows the ticks, not everything
     * that reads the queue (the whole app recomposed ten times a second).
     */
    val position: StateFlow<Long> = _position.asStateFlow()

    private var controller: MediaController? = null
    private var connecting: ListenableFuture<MediaController>? = null
    private var ticker: Job? = null
    private var hadSongs = false

    /** Adds songs to the queue as they are found ([playSongs]); [letGoLater]: then [disconnect]. */
    private var continuing: Job? = null
    private var letGoLater = false

    /** While the app is visible (MainActivity's onStart). Starts the service, which restores the queue. */
    fun connect() {
        letGoLater = false
        if (controller != null || connecting != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        connecting = future
        future.addListener({
            // Let go meanwhile (disconnect): not taken up any more.
            if (connecting !== future) return@addListener
            connecting = null
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            hadSongs = false
            c.addListener(listener)
            update()
        }, ContextCompat.getMainExecutor(context))
    }

    init {
        scope.launch { status.collect { s -> _state.value = _state.value.copy(status = s) } }
    }

    /** MainActivity's onStop: let go, so the service can stop when nothing plays. */
    fun disconnect() {
        // Songs are still being found for the queue: once they're in it.
        if (continuing?.isActive == true) {
            letGoLater = true
            return
        }
        ticker?.cancel()
        // Not connected yet: it would connect in the background, and stay.
        connecting?.let(MediaController::releaseFuture)
        connecting = null
        controller?.removeListener(listener)
        controller?.release()
        controller = null
    }

    /** Plays library songs [trackIds] from [start] (a random one when shuffling), replacing the queue. */
    fun play(trackIds: List<Long>, start: Int = 0, origin: String?, shuffle: Boolean = false) =
        playSongs(trackIds.map(QueueSong::Library), start, origin, shuffle)

    /**
     * Plays [songs], library and Spotify songs mixed, from [start] (a random one when shuffling).
     * [more] follow at the end as they come (songs that have to be found first), until another
     * queue is started, this one is emptied or the songs up next are cleared.
     */
    fun playSongs(
        songs: List<QueueSong>,
        start: Int = 0,
        origin: String?,
        shuffle: Boolean = false,
        more: Flow<QueueSong>? = null
    ) {
        val c = controller ?: return
        if (songs.isEmpty()) return
        continuing?.cancel()
        val first = if (shuffle) songs.indices.random() else start.coerceIn(songs.indices)
        c.startQueue(items(songs, origin), first, shuffle)
        c.prepare()
        c.play()
        if (more == null) return
        continuing = scope.launch {
            more.collect { song ->
                controller?.let { c ->
                    c.addMediaItems(c.mediaItemCount, items(listOf(song), origin).map { it.marked(Extras.CONTINUES) })
                }
            }
        }.also { job ->
            job.invokeOnCompletion { scope.launch { if (letGoLater && continuing === job) disconnect() } }
        }
    }

    /** Plays [song] in the current one's place; the rest of the queue stays. Without a queue it is the queue. */
    fun playInstead(song: QueueSong, origin: String?) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return playSongs(listOf(song), origin = origin)
        c.replaceMediaItem(c.currentMediaItemIndex, items(listOf(song), origin).single().marked(Extras.INSTEAD))
        c.prepare()
        c.play()
    }

    fun playNext(trackIds: List<Long>, origin: String?) = playNextSongs(trackIds.map(QueueSong::Library), origin)

    fun playNextSongs(songs: List<QueueSong>, origin: String?) {
        val c = controller ?: return
        val at = if (c.mediaItemCount == 0) 0 else c.currentMediaItemIndex + 1
        c.addMediaItems(at, items(songs, origin))
    }

    fun addToQueue(trackIds: List<Long>, origin: String?) = addSongsToQueue(trackIds.map(QueueSong::Library), origin)

    /** At the end of the Next Up block, before the rest of the queue (as on the desktop). */
    fun addSongsToQueue(songs: List<QueueSong>, origin: String?) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return c.addMediaItems(items(songs, origin))
        var at = c.currentMediaItemIndex + 1
        while (at < c.mediaItemCount &&
            c.getMediaItemAt(at).mediaMetadata.extras?.getBoolean(Extras.NEXT_UP) == true
        ) {
            at++
        }
        c.addMediaItems(at, items(songs, origin))
    }

    fun playPause() {
        controller?.playOrPause()
    }

    fun next() = controller?.seekToNext()

    /** Back to the start, or the song before when near the start (Media3's rule, as on the desktop). */
    fun previous() = controller?.seekToPrevious()

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        _position.value = positionMs
    }

    fun skipTo(index: Int) {
        controller?.seekToDefaultPosition(index)
        controller?.play()
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    /** Off → all → one → off. */
    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    /** Spotify Connect: Spotify's playback moves from another device to this phone. */
    fun playOnThisPhone() = onPlayOnThisPhone()

    /** Set by the container (App Remote lives there). */
    var onPlayOnThisPhone: () -> Unit = {}

    fun remove(index: Int) = controller?.removeMediaItem(index)

    fun move(from: Int, to: Int) = controller?.moveMediaItem(from, to)

    /** Everything after the current song. */
    fun clearUpNext() {
        val c = controller ?: return
        continuing?.cancel()
        val after = c.currentMediaItemIndex + 1
        if (after < c.mediaItemCount) c.removeMediaItems(after, c.mediaItemCount)
        if (c.currentMediaItemIndex > 0) c.removeMediaItems(0, c.currentMediaItemIndex)
    }

    private fun items(songs: List<QueueSong>, origin: String?) = songs.map { song ->
        when (song) {
            is QueueSong.Library -> MediaItem.Builder().setMediaId(MediaIds.track(song.trackId, origin)).build()

            is QueueSong.Stream ->
                streamMediaItem(song.uri, song.title, song.artists, song.album, song.durationMs, song.imageUrl, origin)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = update()
    }

    private fun update() {
        val c = controller ?: return
        // Emptied by the user: nothing more follows, also when it's filled anew.
        if (c.mediaItemCount == 0) continuing?.cancel()
        val songs = (0 until c.mediaItemCount).map { index ->
            val item = c.getMediaItemAt(index)
            val metadata = item.mediaMetadata
            Song(
                index = index,
                mediaId = item.mediaId,
                title = metadata.title?.toString().orEmpty(),
                artist = metadata.artist?.toString(),
                album = metadata.albumTitle?.toString(),
                coverKey = metadata.extras?.getString(Extras.COVER_KEY),
                durationMs = metadata.durationMs ?: 0,
                artists = metadata.extras?.getStringArrayList(Extras.ARTISTS).orEmpty(),
                imageUrl = metadata.extras?.getString(Extras.IMAGE_URL),
                isStream = MediaIds.streamUri(item.mediaId) != null,
                uid = item.queueUid ?: index.toLong(),
                nextUp = metadata.extras?.getBoolean(Extras.NEXT_UP) == true
            )
        }
        if (songs.isNotEmpty()) hadSongs = true
        // The queue is in play order, shuffled or not (MixedQueue).
        val currentIndex = c.currentMediaItemIndex
        _state.value = State(
            queue = songs,
            current = songs.getOrNull(currentIndex),
            emptied = hadSongs && songs.isEmpty(),
            upNext = songs.drop(currentIndex + 1),
            isPlaying = c.isPlaying,
            playWhenReady = c.playWhenReady,
            waiting = c.playWhenReady && c.playbackState == Player.STATE_BUFFERING,
            showsPause = PlayButton.showsPause(c.playWhenReady, c.playbackState),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: songs.getOrNull(currentIndex)?.durationMs ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            error = c.playerError?.message,
            status = status.value
        )
        _position.value = c.currentPosition.coerceAtLeast(0)
        ticker?.cancel()
        if (c.isPlaying) {
            ticker = scope.launch {
                while (isActive) {
                    // About ten times a second, often enough for the lyrics to follow the song; on
                    // the steady motions' grid, so the line and the seek bar move in their frames.
                    delay(FrameGrid.untilNext(SystemClock.uptimeMillis(), POSITION_STEPS))
                    _position.value = c.currentPosition.coerceAtLeast(0)
                }
            }
        }
    }
}

/**
 * Replaces the queue with [items], [first] playing. Shuffle goes on first: MixedQueue shuffles a
 * new queue whole around its first song then; turned on after, it keeps the songs before
 * [first] as played, and they never play.
 */
internal fun Player.startQueue(items: List<MediaItem>, first: Int, shuffle: Boolean) {
    shuffleModeEnabled = shuffle
    setMediaItems(items, first, 0)
}

/** What the play/pause button does: what it shows, also while a Spotify song is starting. */
internal fun Player.playOrPause() {
    if (PlayButton.showsPause(playWhenReady, playbackState)) return pause()
    if (playbackState == Player.STATE_ENDED) seekToDefaultPosition()
    // After an error (Spotify couldn't play): try again.
    if (playbackState == Player.STATE_IDLE) prepare()
    play()
}

/** The play position's ticks, in steps of the frame grid: three, about 100 ms. */
private const val POSITION_STEPS = 3
