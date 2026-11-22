package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistRow
import io.github.sobakah.jewelcase.mobile.library.db.TrackRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val library = (application as JewelcaseApplication).container.library
    private val dao = library.dao

    val state: StateFlow<Library.State> = library.state
    val albums: StateFlow<List<AlbumEntity>?> = dao.albums().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val artists: StateFlow<List<ArtistRow>?> = dao.artists().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val songs: StateFlow<List<TrackRow>?> = dao.songs().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun folderChosen(treeUri: Uri) = library.folderChosen(treeUri)

    fun rescan() = library.rescan()
}
