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
import io.github.sobakah.jewelcase.mobile.playback.SpotifySide

/**
 * The Spotify app, played through App Remote (DESIGN.md §6.1): connects when a Spotify song is
 * to play (half a second, measured in phase 0), holds commands until then, and passes every
 * player state on to [onState] for the hand-over. Failures go to [onFailure] in words for the
 * player. Everything runs on the main thread, as the player does.
 */
class SpotifyRemote(private val context: Context, private val clientId: () -> String?) : SpotifySide {
    var onState: (EndDetector.State) -> Unit = {}
    var onFailure: (String) -> Unit = {}

    /** Whether a Spotify song plays for the queue: only then is a lost connection made again. */
    var needed: () -> Boolean = { false }

    private val main = Handler(Looper.getMainLooper())
    private var remote: SpotifyAppRemote? = null
    private var connecting = false
    private val retry = ReconnectRule()
    private val waiting = mutableListOf<Pair<String, (SpotifyAppRemote) -> CallResult<*>>>()

    override fun play(uri: String) = send("play $uri") { it.playerApi.play(uri) }

    override fun pause() {
        // Nothing to pause when not connected: Spotify isn't playing for us.
        if (remote?.isConnected == true) send("pause") { it.playerApi.pause() }
    }

    override fun resume() = send("resume") { it.playerApi.resume() }

    override fun seekTo(positionMs: Long) = send("seek ${positionMs / 1000} s") { it.playerApi.seekTo(positionMs) }

    /** Spotify Connect: move Spotify's playback from another device to this phone. */
    fun switchToThisPhone() = send("switch to this phone") { it.connectApi.connectSwitchToLocalDevice() }

    fun disconnect() {
        retry.connected()
        waiting.clear()
        remote?.let(SpotifyAppRemote::disconnect)
        remote = null
        connecting = false
    }

    private fun send(what: String, call: (SpotifyAppRemote) -> CallResult<*>) {
        val connected = remote?.takeIf { it.isConnected }
        if (connected != null) return run(connected, what, call)
        waiting += what to call
        connect()
    }

    private fun run(appRemote: SpotifyAppRemote, what: String, call: (SpotifyAppRemote) -> CallResult<*>) {
        val sent = SystemClock.elapsedRealtime()
        call(appRemote)
            .setResultCallback { Log.d(TAG, "$what: done after ${SystemClock.elapsedRealtime() - sent} ms") }
            .setErrorCallback { error ->
                Log.w(TAG, "$what failed: ${error.javaClass.simpleName}: ${error.message}")
                onMain { onFailure(describe(error)) }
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
                            Log.d(
                                TAG,
                                "state: ${s.uri ?: "no song"} ${s.positionMs / 1000.0}/${s.durationMs / 1000.0} s" +
                                    "${if (s.paused) " paused" else ""} speed ${s.speed}"
                            )
                            onMain { onState(s) }
                        }
                        .setErrorCallback { Log.w(TAG, "subscription: ${it.message}") }
                    val queued = waiting.toList()
                    waiting.clear()
                    queued.forEach { (what, call) -> run(appRemote, what, call) }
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
                    if (retry.lost(wasConnected = lost && needed())) {
                        // A connection that worked dropped (seen while the Spotify app was looked
                        // at): connect again once before calling it an error. Spotify's states
                        // come again with the new subscription; commands meanwhile wait.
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

/**
 * When App Remote connects again by itself: once after a connection that worked is lost while
 * a Spotify song plays (else it would start the Spotify app for nothing); if
 * that attempt fails too, it's an error (shown, and Play tries again). A connection that comes
 * up allows the next retry.
 */
internal class ReconnectRule {
    private var retried = false

    fun connected() {
        retried = false
    }

    /** A connection failed ([wasConnected]: one that worked was lost). True: connect again. */
    fun lost(wasConnected: Boolean): Boolean {
        if (!wasConnected || retried) return false
        retried = true
        return true
    }
}
