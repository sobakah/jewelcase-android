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
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.MainActivity
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.db.QueueEntryEntity
import io.github.sobakah.jewelcase.mobile.library.db.QueueStateEntity
import io.github.sobakah.jewelcase.mobile.words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch

/**
 * Plays the queue in the background with one media session: the notification, lock screen,
 * Bluetooth buttons and Now Playing all see it (DESIGN.md §6). The session's player is
 * [MixedPlayer]: library songs through ExoPlayer, Spotify songs through App Remote. Media3's
 * `SimpleBasePlayer`, which it is built on, is `@UnstableApi`.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var exo: ExoPlayer

    /** The second player, for crossfades. */
    private lateinit var fader: ExoPlayer
    private var crossfadeSeconds = 0
    private var crossfadeAlbums = false
    private lateinit var player: MixedPlayer
    private var session: MediaSession? = null
    private val container by lazy { (application as JewelcaseApplication).container }
    private val dao by lazy { container.library.dao }
    private var replayGainMode = ReplayGainMode.Auto
    private var saveQueueJob: Job? = null
    private var savePlaying: Job? = null

    override fun onCreate() {
        super.onCreate()
        exo = ExoPlayer.Builder(this)
            .setAudioAttributes(ExoLocal.MUSIC, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        // Without the audio focus until a crossfade hands it over (ExoLocal).
        fader = ExoPlayer.Builder(this)
            .setAudioAttributes(ExoLocal.MUSIC, false)
            .setHandleAudioBecomingNoisy(true)
            .build()
        offload(true)
        for (each in listOf(exo, fader)) each.addAudioOffloadListener(offloadLog)
        player = MixedPlayer(
            exo,
            container.spotifyRemote,
            fader,
            words = { getString(R.string.player_file_failed, it.words(this)) }
        ) { Log.i(TAG, it) }
        player.local.crossfadeFor = ::crossfade
        container.spotifyRemote.onState = player.queue::spotifyState
        container.spotifyRemote.onFailure = player.queue::spotifyFailed
        container.spotifyRemote.onCommandFailed = player.queue::spotifyCommandFailed
        container.spotifyRemote.needed = { player.queue.playsSpotify }
        player.queue.onSpotifyStarted = container::checkSpotifyDevice
        // Songs left after playing long enough go into the listening statistics.
        player.queue.onLeft = container.playLog::left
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
        player.queue.spreadKey = ::spreadKey
        scope.launch {
            container.settings.shuffleAlbums.collect { on ->
                player.queue.albumOf = if (on) ::albumKey else null
                player.queue.reshuffle()
            }
        }
        scope.launch {
            container.settings.crossfadeSeconds.collect {
                crossfadeSeconds = it
                offload(it == 0)
            }
        }
        scope.launch {
            container.settings.crossfadeAlbums.collect { crossfadeAlbums = it }
        }
        scope.launch { restoreQueue() }
    }

    /**
     * Audio offload: the phone's audio hardware decodes the song, and the CPU sleeps while the
     * screen is off (DESIGN.md §9, the power review). Only where the hardware plays gapless, and
     * not with crossfades: two songs play at once then, and their volumes change step by step.
     * Formats the hardware can't take play as before.
     */
    private fun offload(on: Boolean) {
        val mode = if (on) AUDIO_OFFLOAD_MODE_ENABLED else AUDIO_OFFLOAD_MODE_DISABLED
        val preferences = AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(mode)
            .setIsGaplessSupportRequired(true)
            .build()
        for (each in listOf(exo, fader)) {
            each.trackSelectionParameters = each.trackSelectionParameters.buildUpon()
                .setAudioOffloadPreferences(preferences)
                .build()
        }
    }

    /** Whether offload is in use, in the log: the emulator has none, so it's seen on the phone. */
    private val offloadLog = object : ExoPlayer.AudioOffloadListener {
        override fun onOffloadedPlayback(offloadedPlayback: Boolean) {
            Log.i(TAG, "audio offload ${if (offloadedPlayback) "on" else "off"}")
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
        exo.release()
        fader.release()
        container.spotifyRemote.disconnect()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Library songs come from the UI as IDs only (the files and tags come from the library);
     * Spotify songs with their details.
     */
    private val callback = object : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> = scope.future { resolve(mediaItems) }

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

    private suspend fun resolve(items: List<MediaItem>): List<MediaItem> {
        val ids = items.mapNotNull { MediaIds.parse(it.mediaId)?.trackId }.distinct()
        val tracks = dao.tracksById(ids).associateBy { it.id }
        return items.mapNotNull { item ->
            MediaIds.parse(item.mediaId)?.let { p -> return@mapNotNull tracks[p.trackId]?.toMediaItem(p.origin) }
            // A stream keeps what the UI sent (no URI: App Remote plays it by its Spotify URI).
            MediaIds.streamUri(item.mediaId)?.let {
                MediaItem.Builder().setMediaId(item.mediaId).setMediaMetadata(item.mediaMetadata).build()
            }
        }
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
            savePlaying?.cancel()
            savePlaying = if (isPlaying) {
                // Where it is, every few seconds while playing, so a restart comes back close.
                scope.launch {
                    while (true) {
                        delay(5_000)
                        saveState()
                    }
                }
            } else {
                scope.launch { saveState() }
                null
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            val letGo = this@PlaybackService.player.queue.letGo
            if (container.playbackStatus.value.letGo !=
                letGo
            ) {
                container.playbackStatus.update { it.copy(letGo = letGo) }
            }
        }
    }

    /** How long the change from [current] to [next] fades (Jewelcase's rules, [Crossfade]). */
    private fun crossfade(current: MediaItem, next: MediaItem): Long {
        val origins = (0 until player.mediaItemCount).map { MediaIds.parse(player.getMediaItemAt(it).mediaId)?.origin }
        return Crossfade.fadeMs(
            crossfadeSeconds,
            current.mediaMetadata.durationMs ?: 0,
            next.mediaMetadata.durationMs ?: 0,
            sameSong = current.mediaId == next.mediaId,
            albumInOrder = MediaIds.albumInOrder(origins, player.shuffleModeEnabled),
            withinAlbums = crossfadeAlbums
        )
    }

    /** Jewelcase's ReplayGain rules, as ExoPlayer's volume for the current library song. */
    private fun applyReplayGain() {
        val item = player.currentMediaItem ?: return
        if (MediaIds.streamUri(item.mediaId) != null) return
        val (track, album) = item.mediaMetadata.gains()
        val origins = (0 until player.mediaItemCount).map { MediaIds.parse(player.getMediaItemAt(it).mediaId)?.origin }
        val inOrder = MediaIds.albumInOrder(origins, player.shuffleModeEnabled)
        val gain = ReplayGain.gainDb(replayGainMode, inOrder, track, album)
        player.localVolume = ReplayGain.volume(gain)
        Log.d(
            TAG,
            "ReplayGain $replayGainMode, album in order: $inOrder, gain ${gain ?: "none"} dB → volume ${player.localVolume}"
        )
    }

    private fun saveQueueSoon() {
        saveQueueJob?.cancel()
        saveQueueJob = scope.launch {
            delay(500)
            val entries = (0 until player.mediaItemCount).mapNotNull { index ->
                queueEntry(index, player.getMediaItemAt(index))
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

    private fun queueEntry(position: Int, item: MediaItem): QueueEntryEntity? {
        MediaIds.parse(item.mediaId)?.let { return QueueEntryEntity(position, "local", it.trackId, null, it.origin) }
        val uri = MediaIds.streamUri(item.mediaId) ?: return null
        val metadata = item.mediaMetadata
        return QueueEntryEntity(
            position,
            "spotify",
            null,
            uri,
            MediaIds.origin(item.mediaId),
            title = metadata.title?.toString(),
            artists = metadata.extras?.getStringArrayList(Extras.ARTISTS).orEmpty(),
            album = metadata.albumTitle?.toString(),
            durationMs = metadata.durationMs,
            imageUrl = metadata.extras?.getString(Extras.IMAGE_URL)
        )
    }

    private suspend fun loadQueue(): Pair<List<MediaItem>, QueueStateEntity?> {
        val entries = dao.queueEntries()
        val tracks = dao.tracksById(entries.mapNotNull { it.localTrackId }.distinct()).associateBy { it.id }
        val items = entries.mapNotNull { entry ->
            when (entry.kind) {
                "local" -> entry.localTrackId?.let(tracks::get)?.toMediaItem(entry.origin)

                "spotify" -> entry.spotifyUri?.let { uri ->
                    streamMediaItem(
                        uri,
                        entry.title.orEmpty(),
                        entry.artists,
                        entry.album,
                        entry.durationMs ?: 0,
                        entry.imageUrl,
                        entry.origin
                    )
                }

                else -> null
            }
        }
        return items to dao.queueState()
    }

    /** At start: the last queue, paused where it was (Jewelcase's `restore-queue`). */
    private suspend fun restoreQueue() {
        if (!container.settings.restoreQueue.first() || player.mediaItemCount > 0) return
        val (items, state) = loadQueue()
        if (items.isEmpty() || player.mediaItemCount > 0) return
        val index = (state?.currentIndex ?: 0).coerceIn(0, items.size - 1)
        player.restore(
            items,
            index,
            state?.positionMs ?: 0,
            shuffle = state?.shuffle ?: false,
            repeatMode = state?.repeatMode ?: Player.REPEAT_MODE_OFF
        )
    }
}

/**
 * A queue entry's artist and album for spreading a shuffle out: its first artist (as Spotify
 * songs and files both give it, "A, B" or "A feat. B" counting as A) and its album, case aside.
 */
private fun spreadKey(item: MediaItem): SpreadKey {
    val metadata = item.mediaMetadata
    val artist = metadata.artist?.toString()?.let(::leadArtist)
    return SpreadKey(artist, albumKey(item))
}

/** The first of several artists in a credit, lower case (so "Feat." splits as "feat."); null when none. */
internal fun leadArtist(credit: String): String? = credit
    .lowercase()
    .split(", ", " & ", " feat. ", " ft. ", " featuring ", "; ")
    .first()
    .substringBefore(" (feat")
    .substringBefore(" (ft.")
    .trim()
    .ifEmpty { null }

/** A queue entry's album for *Shuffle Whole Albums*: its title and album artist (else artist), case aside. */
private fun albumKey(item: MediaItem): String? {
    val metadata = item.mediaMetadata
    val album = metadata.albumTitle?.toString()?.lowercase()?.ifBlank { null } ?: return null
    val artist = (metadata.albumArtist ?: metadata.artist)?.toString()?.lowercase().orEmpty()
    return "$artist\u0000$album"
}
