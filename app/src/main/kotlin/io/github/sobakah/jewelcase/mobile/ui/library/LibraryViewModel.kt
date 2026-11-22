package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.library.Library
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val library = (application as JewelcaseApplication).container.library

    val state: StateFlow<Library.State> = library.state
    val songCount: StateFlow<Int> = library.dao.trackCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    fun folderChosen(treeUri: Uri) = library.folderChosen(treeUri)

    fun rescan() = library.rescan()
}
