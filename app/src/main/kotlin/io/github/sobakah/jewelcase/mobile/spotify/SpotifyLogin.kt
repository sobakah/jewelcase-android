package io.github.sobakah.jewelcase.mobile.spotify

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The login as the app lives it: started on Connect, finished when the redirect comes back to
 * MainActivity. Phase 0 keeps the tokens in memory only; phase 2 stores them encrypted
 * (DESIGN.md §5.2).
 */
class SpotifyLogin(private val auth: SpotifyAuth, private val scope: CoroutineScope) {

    sealed interface State {
        data object Disconnected : State
        data object InBrowser : State
        data object Finishing : State
        data class Connected(val displayName: String, val scope: String) : State
        data class Failed(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Disconnected)
    val state: StateFlow<State> = _state.asStateFlow()

    private var pending: SpotifyAuth.Pending? = null

    @Volatile
    private var tokens: SpotifyAuth.Tokens? = null

    /** Starts a login and returns the page for the browser. */
    fun begin(clientId: String): String {
        val started = auth.start(clientId)
        pending = started
        _state.value = State.InBrowser
        return auth.authorizeUrl(started)
    }

    /** The redirect arrived (`jewelcase-mobile://callback?…`). */
    fun finish(redirect: String) {
        val started = pending ?: run {
            _state.value = State.Failed("No login was waiting for this answer; connect again")
            return
        }
        pending = null
        _state.value = State.Finishing
        scope.launch(Dispatchers.IO) {
            _state.value = try {
                val code = auth.codeFromRedirect(redirect, started)
                val received = auth.exchange(code, started)
                tokens = received
                State.Connected(auth.displayName(received.accessToken), received.scope)
            } catch (e: Exception) {
                State.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun disconnect() {
        pending = null
        tokens = null
        _state.value = State.Disconnected
    }
}
