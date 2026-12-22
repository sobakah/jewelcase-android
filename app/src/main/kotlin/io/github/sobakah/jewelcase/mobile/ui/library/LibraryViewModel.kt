package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.core.sortKey
import io.github.sobakah.jewelcase.mobile.library.AlbumSort
import io.github.sobakah.jewelcase.mobile.library.AlbumSortKey
import io.github.sobakah.jewelcase.mobile.library.ArtistSort
import io.github.sobakah.jewelcase.mobile.library.ArtistSortKey
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.sortedAlbums
import io.github.sobakah.jewelcase.mobile.library.sortedArtists
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    private val library = container.library
    private val dao = library.dao
    private val settings = container.settings

    val state: StateFlow<Library.State> = library.state
    val albumSort: StateFlow<AlbumSort> = settings.albumSort.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AlbumSort.Artist
    )
    val artistSort: StateFlow<ArtistSort> = settings.artistSort.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ArtistSort.Name
    )

    val albums: StateFlow<List<AlbumEntity>?> = combine(dao.albums(), settings.albumSort) { albums, sort ->
        albums.sortedAlbums(sort) { AlbumSortKey(it.artistSort, it.sortTitle, it.year, it.added) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val artists: StateFlow<List<ArtistRow>?> = combine(dao.artists(), settings.artistSort) { artists, sort ->
        artists.sortedArtists(sort) { ArtistSortKey(it.sortName, it.added) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Albums as a list instead of the cover grid (kept in the settings). */
    val albumsAsList: StateFlow<Boolean> =
        settings.albumsAsList.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setAlbumsAsList(on: Boolean) {
        viewModelScope.launch { settings.setAlbumsAsList(on) }
    }

    /** Artists as a list (as at first) or a grid of pictures (kept in the settings). */
    val artistsAsList: StateFlow<Boolean> =
        settings.artistsAsList.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setArtistsAsList(on: Boolean) {
        viewModelScope.launch { settings.setArtistsAsList(on) }
    }

    fun setAlbumSort(sort: AlbumSort) {
        viewModelScope.launch { settings.setAlbumSort(sort) }
    }

    fun setArtistSort(sort: ArtistSort) {
        viewModelScope.launch { settings.setArtistSort(sort) }
    }

    private val connected = container.spotifyAccount.state.map { it is SpotifyAccount.State.Connected }

    /** Spotify's saved albums that aren't in the library (CONCEPT.md §9.8), sorted as the library's. */
    val savedAlbums: StateFlow<List<SpotifyAlbumEntity>> =
        combine(container.shelfDao.savedAlbums(), connected, settings.albumSort) { albums, on, sort ->
            if (!on) return@combine emptyList()
            albums.sortedAlbums(sort) {
                val artist = sortKey(it.artists.firstOrNull().orEmpty())
                AlbumSortKey(artist, sortKey(it.name), it.year, -(it.savedPosition ?: 0).toLong())
            }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Followed artists whose name isn't among the library's artists, sorted as the library's. */
    val followedArtists: StateFlow<List<SpotifyArtistEntity>> =
        combine(container.shelfDao.followedArtists(), dao.artists(), connected, settings.artistSort) {
                followed,
                artists,
                on,
                sort
            ->
            if (!on) return@combine emptyList()
            val names = artists.map { it.name.lowercase() }.toSet()
            followed.filter { it.name.lowercase() !in names }
                .sortedArtists(sort) { ArtistSortKey(sortKey(it.name), -(it.followedPosition ?: 0).toLong()) }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
