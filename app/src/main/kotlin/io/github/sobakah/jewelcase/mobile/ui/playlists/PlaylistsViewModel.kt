package io.github.sobakah.jewelcase.mobile.ui.playlists

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyLogin
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Phase 0's login spike on the Playlists tab: client ID, Connect, the account's name. */
class PlaylistsViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container

    val clientId: StateFlow<String?> =
        container.settings.spotifyClientId.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val login: StateFlow<SpotifyLogin.State> = container.spotifyLogin.state

    fun saveClientId(value: String) {
        viewModelScope.launch { container.settings.setSpotifyClientId(value) }
    }

    fun forgetClientId() {
        container.spotifyLogin.disconnect()
        viewModelScope.launch { container.settings.setSpotifyClientId(null) }
    }

    /** The page to open in a Custom Tab. */
    fun connect(): String? = clientId.value?.let(container.spotifyLogin::begin)

    fun disconnect() = container.spotifyLogin.disconnect()

    val remote = container.appRemoteSpike

    fun connectRemote() {
        clientId.value?.let(remote::connect)
    }
}
