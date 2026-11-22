package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class ArtistViewModel(application: Application, name: String) : AndroidViewModel(application) {
    private val dao = (application as JewelcaseApplication).container.library.dao
    val albums: StateFlow<List<AlbumEntity>?> = dao.artistAlbums(
        name
    ).stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

/** A library artist: their albums (DESIGN.md §7.3). */
@Composable
fun ArtistScreen(name: String, open: (LibraryKey) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel(key = name) { ArtistViewModel(app, name) }
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(name) },
            navigationIcon = {
                IconButton(onClick = back) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                }
            }
        )
        AlbumGrid(albums, open)
    }
}
