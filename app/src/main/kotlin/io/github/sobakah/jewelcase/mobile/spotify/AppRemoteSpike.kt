package io.github.sobakah.jewelcase.mobile.spotify

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.types.PlayerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Phase 0's App Remote spike (DESIGN.md §9, step 3): plays a list of Spotify songs through the
 * Spotify app and hands over to the next one itself when a song ends, as the mixed queue will.
 * Everything Spotify reports goes to the screen and to logcat (tag `JcAppRemote`), with the
 * time since the spike started, to measure how an end shows up and how long a hand-over takes.
 *
 * Ends and the user's choices are told by [EndDetector].
 */
class AppRemoteSpike(private val context: Context) {

    sealed interface Connection {
        data object Disconnected : Connection
        data object Connecting : Connection
        data object Connected : Connection
        data class Failed(val reason: String) : Connection
    }

    data class NowPlaying(
        val title: String,
        val artist: String,
        val positionMs: Long,
        val durationMs: Long,
        val paused: Boolean,
        val ours: Boolean
    )

    private val _connection = MutableStateFlow<Connection>(Connection.Disconnected)
    val connection: StateFlow<Connection> = _connection.asStateFlow()
    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    /** Play the next song of the list when one ends (else only log the end). */
    var handOver = true

    private val startedAt = SystemClock.elapsedRealtime()
    private var remote: SpotifyAppRemote? = null

    private var songs: List<String> = emptyList()
    private var index = -1
    private var running = false

    private val detector = EndDetector()

    /** When we asked for the current song; null once it plays. */
    private var commandedAt: Long? = null
    private var endedAt: Long? = null
    private var last: PlayerState? = null

    private val expected get() = songs.getOrNull(index)?.takeIf { running }

    fun connect(clientId: String) {
        if (_connection.value is Connection.Connecting || remote?.isConnected == true) return
        _connection.value = Connection.Connecting
        log("connecting (Spotify installed: ${SpotifyAppRemote.isSpotifyInstalled(context)})")
        val params = ConnectionParams.Builder(clientId)
            .setRedirectUri(SpotifyAuth.REDIRECT_URI)
            .showAuthView(true)
            .build()
        val asked = now()
        SpotifyAppRemote.connect(
            context,
            params,
            object : Connector.ConnectionListener {
                override fun onConnected(appRemote: SpotifyAppRemote) {
                    remote = appRemote
                    _connection.value = Connection.Connected
                    log("connected after ${now() - asked} ms")
                    appRemote.playerApi.subscribeToPlayerState()
                        .setEventCallback(::onState)
                        .setErrorCallback { log("subscription error: ${describe(it)}") }
                }

                override fun onFailure(error: Throwable) {
                    remote = null
                    stop()
                    _connection.value = Connection.Failed(describe(error))
                    log("connection failed or lost: ${describe(error)}")
                }
            }
        )
    }

    fun disconnect() {
        remote?.let(SpotifyAppRemote::disconnect)
        remote = null
        stop()
        _connection.value = Connection.Disconnected
        log("disconnected")
    }

    /** Starts the list; returns how many lines were usable. */
    fun start(lines: List<String>): Int {
        songs = lines.mapNotNull(SpotifyUris::parse)
        log("list: ${songs.size} songs (${lines.count { it.isNotBlank() } - songs.size} lines not understood)")
        if (songs.isEmpty()) return 0
        index = 0
        running = true
        endedAt = null
        playCurrent()
        return songs.size
    }

    fun pause() = command("pause") {
        detector.wePaused()
        it.playerApi.pause()
    }

    fun resume() = command("resume") {
        detector.weResumed()
        it.playerApi.resume()
    }

    /** Jumps to 10 s before the end, so a test needn't wait a whole song. */
    fun nearEnd() {
        val duration = last?.track?.duration ?: return log("near end: nothing playing")
        command("seek to ${(duration - 10_000) / 1000} s") { it.playerApi.seekTo((duration - 10_000).coerceAtLeast(0)) }
    }

    /** Puts the list's next song into Spotify's own queue (the other way to hand over). */
    fun queueNext() {
        val next = songs.getOrNull(index + 1) ?: return log("queue next: no next song in the list")
        command("queue #${index + 2} $next") { it.playerApi.queue(next) }
    }

    fun skip() = command("skip next") { it.playerApi.skipNext() }

    private fun stop() {
        running = false
        detector.forget()
    }

    private fun playCurrent() {
        val uri = songs[index]
        commandedAt = now()
        detector.expect(uri)
        command("play #${index + 1} $uri") { it.playerApi.play(uri) }
    }

    private fun command(what: String, call: (SpotifyAppRemote) -> com.spotify.protocol.client.CallResult<*>) {
        val appRemote = remote ?: return log("$what: not connected")
        val sent = now()
        log("→ $what")
        call(appRemote)
            .setResultCallback { log("  $what acknowledged after ${now() - sent} ms") }
            .setErrorCallback { log("  $what failed: ${describe(it)}") }
    }

    private fun onState(state: PlayerState) {
        val track = state.track
        val at = now()
        val ours = track != null && track.uri == expected
        log(
            "state: ${track?.name ?: "-"} (${track?.uri ?: "-"}) ${state.playbackPosition / 1000.0}/" +
                "${(track?.duration ?: 0) / 1000.0} s${if (state.isPaused) " paused" else ""} " +
                "speed ${state.playbackSpeed}${if (ours) " [ours]" else ""}"
        )
        _nowPlaying.value = track?.let {
            NowPlaying(
                it.name.orEmpty(),
                it.artist?.name.orEmpty(),
                state.playbackPosition,
                it.duration,
                state.isPaused,
                ours
            )
        }

        last = state
        if (!running) return
        val verdict = detector.observe(
            EndDetector.State(
                uri = track?.uri,
                positionMs = state.playbackPosition,
                durationMs = track?.duration ?: 0,
                paused = state.isPaused,
                speed = state.playbackSpeed,
                atMs = at
            )
        )
        when (verdict) {
            EndDetector.Verdict.Nothing -> Unit

            EndDetector.Verdict.Started -> {
                commandedAt?.let { log("▶ #${index + 1} plays ${at - it} ms after the command") }
                endedAt?.let { log("  hand-over gap: ${at - it} ms from the detected end") }
                commandedAt = null
                endedAt = null
            }

            is EndDetector.Verdict.Ended -> ended(verdict.how, verdict.movedTo)

            is EndDetector.Verdict.UserChoice -> {
                log(
                    "✋ ${verdict.movedTo ?: "nothing"} with ${verdict.leftMs?.div(
                        1000.0
                    ) ?: "?"} s of ours left: the user's choice, letting go"
                )
                stop()
            }
        }
    }

    private fun ended(how: String, movedTo: String? = null) {
        endedAt = now()
        log("■ #${index + 1} ended: $how")
        val next = songs.getOrNull(index + 1)
        if (next == null) {
            log("list done")
            stop()
            return
        }
        index++
        if (movedTo == next) {
            // Spotify's queue had it (Queue Next): it already plays.
            log("  Spotify plays our next song itself (from its queue)")
            detector.expect(next, alreadyPlaying = true)
            commandedAt = null
            endedAt = null
        } else if (handOver) {
            playCurrent()
        } else {
            log("  hand-over is off; not playing #${index + 1}")
            stop()
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun log(line: String) {
        val stamped = "+%.3f s %s".format((now() - startedAt) / 1000.0, line)
        Log.i(TAG, stamped)
        _log.update { (it + stamped).takeLast(200) }
    }

    private fun describe(error: Throwable) = "${error.javaClass.simpleName}: ${error.message}"

    private companion object {
        const val TAG = "JcAppRemote"
    }
}
