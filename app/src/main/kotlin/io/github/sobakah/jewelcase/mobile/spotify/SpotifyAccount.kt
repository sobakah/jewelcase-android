package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.plainMessage
import io.github.sobakah.jewelcase.mobile.settings.Settings
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Spotify account (DESIGN.md §5.2): Connect opens Spotify's login in a Custom Tab, the
 * redirect comes back to MainActivity, the tokens go into the [TokenStore] (encrypted) and the
 * account's name into the settings. Connected stays connected across restarts until
 * Disconnect, or until Spotify no longer takes the refresh token.
 */
class SpotifyAccount(
    private val auth: SpotifyAuth,
    private val tokens: TokenStore,
    private val settings: Settings,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    /** A failure as the user reads it. */
    private val words: (Throwable) -> String = ::plainMessage
) {
    sealed interface State {
        /** Not known yet (reading the stored login). */
        data object Starting : State
        data object Disconnected : State
        data object InBrowser : State
        data object Finishing : State

        /** [problem]: why *Connect Again* failed; the login from before still holds. */
        data class Connected(val userId: String, val name: String, val problem: String? = null) : State
        data class Failed(val reason: String) : State

        /** Spotify no longer takes the login (revoked, or expired): connect again. */
        data object LoggedOut : State
    }

    private val _state = MutableStateFlow<State>(State.Starting)
    val state: StateFlow<State> = _state.asStateFlow()
    val connected: Flow<Boolean> = _state.map { it is State.Connected }

    /** Called once a login finished, to read the playlists. */
    var onConnected: () -> Unit = {}

    /** Called on Disconnect, to forget the account's playlists. */
    var onForget: suspend () -> Unit = {}

    private var pending: SpotifyAuth.Pending? = null

    /** Where a login under way started from: *Connect Again* starts while connected. */
    private var before: State = State.Disconnected

    init {
        scope.launch {
            val stored = withContext(Dispatchers.IO) {
                try {
                    tokens.load() != null
                } catch (_: IOException) {
                    // There, but not readable right now: the next request reads them again.
                    true
                }
            }
            val user = settings.spotifyUser.first()
            _state.value = if (stored && user != null) State.Connected(user.first, user.second) else State.Disconnected
        }
    }

    /**
     * Whether the stored login lacks a permission added since ([SpotifyAuth.ADDED]), so the
     * app asks to *Connect Again*; waits until the stored login is read.
     */
    suspend fun needsConnectAgain(): Boolean = state.first { it != State.Starting } is State.Connected &&
        SpotifyAuth.lacksAdded(settings.spotifyScopes.first())

    /** Starts a login and returns the page for the browser. */
    fun begin(clientId: String): String {
        val started = auth.start(clientId)
        pending = started
        _state.value.let { if (it != State.InBrowser && it != State.Finishing) before = it }
        _state.value = State.InBrowser
        return auth.authorizeUrl(started)
    }

    /** The redirect arrived (`jewelcase-mobile://callback?…`). */
    fun finish(redirect: String) {
        val started = pending ?: run {
            // An old answer opened again: the login there is stays.
            if (_state.value is State.Connected || _state.value == State.Finishing) return
            _state.value = State.Failed(
                words(
                    WordedException(
                        R.string.spotify_error_no_login_waiting,
                        message = "No login was waiting for this answer; connect again"
                    )
                )
            )
            return
        }
        pending = null
        _state.value = State.Finishing
        scope.launch {
            _state.value = try {
                val user = withContext(Dispatchers.IO) {
                    val code = auth.codeFromRedirect(redirect, started)
                    val received = auth.exchange(code, started)
                    val refresh =
                        received.refreshToken ?: throw SpotifyAuth.AuthException(
                            R.string.spotify_error_incomplete,
                            message = "Spotify sent no refresh token"
                        )
                    // Saved last: a login that fails before leaves the old one as it was.
                    val user = auth.me(received.accessToken)
                    tokens.save(StoredTokens(received.accessToken, refresh, clock() + received.expiresInSeconds * 1000))
                    user to received.scope.split(' ').filter { it.isNotEmpty() }.toSet()
                }.let { (user, scopes) ->
                    settings.setSpotifyUser(user.id, user.displayName, scopes)
                    user
                }
                onConnected()
                State.Connected(user.id, user.displayName)
            } catch (e: Exception) {
                (before as? State.Connected)?.copy(problem = words(e)) ?: State.Failed(words(e))
            }
        }
    }

    /** The browser was closed without an answer: back to where it was. */
    fun cancelIfWaiting() {
        if (_state.value == State.InBrowser) {
            pending = null
            _state.value = before
        }
    }

    /** Spotify refused the refresh token (the API cleared it already). */
    fun loggedOut() {
        scope.launch {
            withContext(Dispatchers.IO) { tokens.clear() }
            _state.value = State.LoggedOut
        }
    }

    fun disconnect() {
        pending = null
        scope.launch {
            withContext(Dispatchers.IO) { tokens.clear() }
            settings.setSpotifyUser(null, null)
            onForget()
            _state.value = State.Disconnected
        }
    }
}
