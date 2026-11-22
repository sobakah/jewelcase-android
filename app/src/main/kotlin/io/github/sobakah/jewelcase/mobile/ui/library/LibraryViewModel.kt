package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    private val library = container.library
    private val dao = library.dao
    private val settings = container.settings

    val state: StateFlow<Library.State> = library.state
    val albums: StateFlow<List<AlbumEntity>?> = dao.albums().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val artists: StateFlow<List<ArtistRow>?> = dao.artists().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val connected = container.spotifyAccount.state.map { it is SpotifyAccount.State.Connected }

    /** Spotify's saved albums that aren't in the library (CONCEPT.md §9.8). */
    val savedAlbums: StateFlow<List<SpotifyAlbumEntity>> = combine(container.shelfDao.savedAlbums(), connected) {
            albums,
            on
        ->
        if (on) albums else emptyList()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Followed artists whose name isn't among the library's artists. */
    val followedArtists: StateFlow<List<SpotifyArtistEntity>> =
        combine(container.shelfDao.followedArtists(), dao.artists(), connected) { followed, artists, on ->
            val names = artists.orEmpty().map { it.name.lowercase() }.toSet()
            if (on) followed.filter { it.name.lowercase() !in names } else emptyList()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Connected with a login from before `user-follow-read`. */
    val needsFollowPermission: StateFlow<Boolean> = combine(settings.spotifyScopes, connected) { scopes, on ->
        on && SpotifyAuth.FOLLOW_READ !in scopes.orEmpty()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val showSpotifyAlbums: StateFlow<Boolean> = settings.showSpotifyAlbums.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        false
    )
    val showSpotifyArtists: StateFlow<Boolean> = settings.showSpotifyArtists.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        false
    )

    fun toggleSpotifyAlbums() {
        viewModelScope.launch { settings.setShowSpotifyAlbums(!showSpotifyAlbums.value) }
    }

    fun toggleSpotifyArtists() {
        viewModelScope.launch { settings.setShowSpotifyArtists(!showSpotifyArtists.value) }
    }

    fun folderChosen(treeUri: Uri) = library.folderChosen(treeUri)

    fun rescan() = library.rescan()
}
