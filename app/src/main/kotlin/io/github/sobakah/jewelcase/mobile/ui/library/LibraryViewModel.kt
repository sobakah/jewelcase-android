package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sobakah.jewelcase.mobile.core.TagException
import io.github.sobakah.jewelcase.mobile.library.MusicFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Phase 0's tag spike (DESIGN.md §9): reads every file's tags once and reports the counts
 * and the time. Phase 1 replaces it with the real scan into Room.
 */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface State {
        data object NoFolder : State
        data class Scanning(val done: Int, val total: Int) : State
        data class Scanned(
            val songs: Int,
            val withIsrc: Int,
            val withLyrics: Int,
            val withSyncedLyrics: Int,
            val unreadable: Int,
            val listMillis: Long,
            val readMillis: Long
        ) : State
    }

    private val _state = MutableStateFlow<State>(State.NoFolder)
    val state: StateFlow<State> = _state.asStateFlow()

    fun folderChosen(treeUri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        viewModelScope.launch {
            _state.value = State.Scanning(0, 0)
            _state.value = withContext(Dispatchers.IO) { scan(MusicFolder(resolver, treeUri)) }
        }
    }

    private fun scan(folder: MusicFolder): State.Scanned {
        val start = SystemClock.elapsedRealtime()
        val documents = folder.audioDocuments()
        val listed = SystemClock.elapsedRealtime()
        var withIsrc = 0
        var withLyrics = 0
        var withSynced = 0
        var unreadable = 0
        documents.forEachIndexed { index, document ->
            try {
                val tags = folder.readTags(document)
                if (tags.isrc != null) withIsrc++
                if (tags.hasLyrics) withLyrics++
                if (tags.lyricsSynced) withSynced++
            } catch (_: TagException) {
                unreadable++
            }
            if (index % 25 == 0) _state.value = State.Scanning(index, documents.size)
        }
        return State.Scanned(
            songs = documents.size,
            withIsrc = withIsrc,
            withLyrics = withLyrics,
            withSyncedLyrics = withSynced,
            unreadable = unreadable,
            listMillis = listed - start,
            readMillis = SystemClock.elapsedRealtime() - listed
        )
    }
}
