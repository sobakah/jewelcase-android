package io.github.sobakah.jewelcase.mobile.spotify

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.PlayerState
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.playback.SpotifyCommand
import io.github.sobakah.jewelcase.mobile.playback.SpotifySide

/**
 * The Spotify app, played through App Remote (DESIGN.md §6.1): connects when a Spotify song is
 * to play (half a second), holds commands until then, and passes every
 * player state on to [onState] for the hand-over. Failures go to [onFailure] in words for the
 * player. Everything runs on the main thread, as the player does.
 */
class SpotifyRemote(private val context: Context, private val clientId: () -> String?) : SpotifySide {
    var onState: (EndDetector.State) -> Unit = {}
    var onFailure: (String) -> Unit = {}

    /** The answer to [askState]. */
    var onAnswer: (EndDetector.State) -> Unit = {}

    /** Spotify refused a command (connected): which, and why in words for the player. */
    var onCommandFailed: (SpotifyCommand, String) -> Unit = { _, reason -> onFailure(reason) }

    /** Whether a Spotify song plays for the queue: only then is a lost connection made again. */
    var needed: () -> Boolean = { false }

    private val main = Handler(Looper.getMainLooper())
    private var remote: SpotifyAppRemote? = null
    private var connecting = false
    private val retry = ReconnectRule()
    private class Command(val kind: SpotifyCommand, val what: String, val call: (SpotifyAppRemote) -> CallResult<*>)

    private val waiting = WaitingCommands<Command> { it.kind }

    override fun play(uri: String) = send(SpotifyCommand.Play, "play $uri") { it.playerApi.play(uri) }

    override fun pause() {
        val command = Command(SpotifyCommand.Pause, "pause") { it.playerApi.pause() }
        val connected = remote?.takeIf { it.isConnected }
        if (connected != null) run(connected, command) else waiting.pause(command, retry.reconnecting)
    }

    override fun resume() = send(SpotifyCommand.Resume, "resume") { it.playerApi.resume() }

    override fun seekTo(positionMs: Long) =
        send(SpotifyCommand.Seek, "seek ${positionMs / 1000} s") { it.playerApi.seekTo(positionMs) }

    /** Asks the Spotify app on the phone, not the Web API. Without a connection nothing is asked. */
    override fun askState() {
        val connected = remote?.takeIf { it.isConnected } ?: return
        connected.playerApi.playerState
            .setResultCallback { state ->
                val s = state.toDetectorState()
                Log.d(TAG, "asked: ${s.words()}")
                onMain { onAnswer(s) }
            }
            .setErrorCallback { Log.w(TAG, "asking failed: ${it.message}") }
    }

    /** Spotify Connect: move Spotify's playback from another device to this phone. */
    fun switchToThisPhone() =
        send(SpotifyCommand.Other, "switch to this phone") { it.connectApi.connectSwitchToLocalDevice() }

    fun disconnect() {
        retry.stopped()
        waiting.clear()
        remote?.let(SpotifyAppRemote::disconnect)
        remote = null
        connecting = false
    }

    private fun send(kind: SpotifyCommand, what: String, call: (SpotifyAppRemote) -> CallResult<*>) {
        val command = Command(kind, what, call)
        val connected = remote?.takeIf { it.isConnected }
        if (connected != null) return run(connected, command)
        waiting.add(command)
        connect()
    }

    private fun run(appRemote: SpotifyAppRemote, command: Command) {
        val sent = SystemClock.elapsedRealtime()
        command.call(appRemote)
            .setResultCallback { Log.d(TAG, "${command.what}: done after ${SystemClock.elapsedRealtime() - sent} ms") }
            .setErrorCallback { error ->
                Log.w(TAG, "${command.what} failed: ${error.javaClass.simpleName}: ${error.message}")
                onMain { onCommandFailed(command.kind, describe(error)) }
            }
    }

    private fun connect() {
        if (connecting) return
        if (!SpotifyAppRemote.isSpotifyInstalled(context)) return fail(context.getString(R.string.spotify_error_no_app))
        val id = clientId() ?: return fail(context.getString(R.string.spotify_error_no_client))
        connecting = true
        val asked = SystemClock.elapsedRealtime()
        val params = ConnectionParams.Builder(id)
            .setRedirectUri(SpotifyAuth.REDIRECT_URI)
            .showAuthView(true)
            .build()
        SpotifyAppRemote.connect(
            context,
            params,
            object : Connector.ConnectionListener {
                override fun onConnected(appRemote: SpotifyAppRemote) = onMain {
                    connecting = false
                    remote = appRemote
                    retry.connected()
                    Log.i(TAG, "connected after ${SystemClock.elapsedRealtime() - asked} ms")
                    appRemote.playerApi.subscribeToPlayerState()
                        .setEventCallback { state ->
                            val s = state.toDetectorState()
                            // Every state, for telling what Spotify reported (tag JcAppRemote).
                            Log.d(TAG, "state: ${s.words()}")
                            onMain { onState(s) }
                        }
                        .setErrorCallback { Log.w(TAG, "subscription: ${it.message}") }
                    waiting.take().forEach { run(appRemote, it) }
                }

                // Also when a connection that worked is lost later (Spotify stopped, say).
                override fun onFailure(error: Throwable) = onMain {
                    connecting = false
                    val lost = remote != null
                    remote = null
                    Log.w(
                        TAG,
                        "connection ${if (lost) "lost" else "failed"}: ${error.javaClass.simpleName}: ${error.message}"
                    )
                    if (retry.lost(wasConnected = lost && needed(), SystemClock.elapsedRealtime())) {
                        // A connection that worked dropped (seen while the Spotify app was looked
                        // at): connect again before calling it an error, at most once a minute.
                        // Spotify's states come again with the new subscription; commands
                        // meanwhile wait, a pause too.
                        Log.i(TAG, "connecting again")
                        connect()
                    } else {
                        fail(describe(error))
                    }
                }
            }
        )
    }

    private fun fail(reason: String) {
        retry.stopped()
        waiting.clear()
        onFailure(reason)
    }

    private fun describe(error: Throwable): String = when (error) {
        is CouldNotFindSpotifyApp -> context.getString(R.string.spotify_error_no_app)

        is NotLoggedInException -> context.getString(R.string.spotify_error_not_logged_in)

        is UserNotAuthorizedException, is AuthenticationFailedException ->
            context.getString(R.string.spotify_error_not_authorized)

        is OfflineModeException -> context.getString(R.string.spotify_error_offline)

        else -> context.getString(R.string.spotify_error_other, error.message ?: error.javaClass.simpleName)
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private companion object {
        const val TAG = "JcAppRemote"

        fun EndDetector.State.words() = "${uri ?: "no song"} ${positionMs / 1000.0}/${durationMs / 1000.0} s" +
            "${if (paused) " paused" else ""} speed $speed"

        fun PlayerState.toDetectorState() = EndDetector.State(
            uri = track?.uri,
            positionMs = playbackPosition,
            durationMs = track?.duration ?: 0,
            paused = isPaused,
            speed = playbackSpeed,
            atMs = SystemClock.elapsedRealtime()
        )
    }
}

/** The commands that wait for App Remote's connection, in order. */
internal class WaitingCommands<C>(private val kindOf: (C) -> SpotifyCommand) {
    private val waiting = mutableListOf<C>()

    fun add(command: C) {
        waiting += command
    }

    /**
     * The queue left the Spotify song, or paused it: what would play it doesn't wait any longer.
     * Before the first connection Spotify plays nothing for us, so that's all; while a lost one is
     * made again ([reconnecting]) it still plays our song, so [command] waits too, after a seek.
     */
    fun pause(command: C, reconnecting: Boolean) {
        waiting.removeAll {
            when (kindOf(it)) {
                SpotifyCommand.Play, SpotifyCommand.Resume -> true
                SpotifyCommand.Seek -> !reconnecting
                SpotifyCommand.Pause, SpotifyCommand.Other -> false
            }
        }
        if (reconnecting) waiting += command
    }

    /** All of them; none waits afterwards. */
    fun take(): List<C> = waiting.toList().also { waiting.clear() }

    fun clear() = waiting.clear()
}

/**
 * When App Remote connects again by itself: after a connection that worked is lost while a
 * Spotify song plays (else it would start the Spotify app for nothing), at most once in
 * [windowMs]. A loss within that time of the last retry, or a failed attempt, is an error (shown,
 * and Play tries again): a connection that drops each time it comes up doesn't start the
 * Spotify app over and over.
 */
internal class ReconnectRule(private val windowMs: Long = 60_000) {
    private var lastRetryAt: Long? = null

    /** A retry's connection is being made: commands wait for it, a pause too. */
    var reconnecting = false
        private set

    fun connected() {
        reconnecting = false
    }

    /** The connection was let go on purpose. */
    fun stopped() {
        reconnecting = false
    }

    /** A connection failed ([wasConnected]: one that worked was lost) at [now] (ms). True: connect again. */
    fun lost(wasConnected: Boolean, now: Long): Boolean {
        val recent = lastRetryAt?.let { now - it < windowMs } == true
        reconnecting = wasConnected && !recent
        if (reconnecting) lastRetryAt = now
        return reconnecting
    }
}
