package io.github.sobakah.jewelcase.mobile.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.core.buildLibrary
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The local library: the chosen music folder, its scans, and the database the screens read
 * (DESIGN.md §4). Scans run at start and when the app comes back, at most every few minutes.
 */
class Library(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: Settings,
    val db: LibraryDatabase,
    /** The scan's changed and removed songs' embedded covers ([Scanner]). */
    forgetCovers: (Collection<String>) -> Unit = {}
) {
    sealed interface State {
        /** Not known yet (settings loading). */
        data object Starting : State
        data object NoFolder : State

        /** The folder was chosen once, but the permission to read it is gone. */
        data object FolderLost : State
        data class Scanning(val done: Int, val total: Int) : State
        data class Ready(val last: ScanResult?) : State
        data class Failed(val reason: String) : State
    }

    /** Told after a scan that changed songs or albums (to match Spotify songs again). */
    var onChanged: () -> Unit = {}

    private val _state = MutableStateFlow<State>(State.Starting)
    val state: StateFlow<State> = _state.asStateFlow()

    val dao = db.dao()

    /** lyrembed's aliases from the desktop's sync: artists spelt differently are one. */
    @Volatile
    private var aliases = ""

    /** The aliases of the last grouping, kept in the settings once it's stored. */
    @Volatile
    private var groupedWith = ""
    private val scanner = Scanner(
        RoomLibraryStore(db),
        group = { tracks ->
            groupedWith = aliases
            buildLibrary(tracks, groupedWith)
        },
        forgetCovers = forgetCovers
    )

    init {
        // New aliases group the artists again (and the matches are redone after it); the same ones
        // at the next start don't.
        scope.launch {
            settings.artistAliases.collect { text ->
                aliases = text
                if (text != settings.groupedAliases.first()) scan(regroup = true)
            }
        }
    }
    private val scans = SerialScans(::scanNow)
    private var lastScanAt = 0L

    /** Plays and playlist songs were linked to their files since the app started. */
    private var linked = false

    /**
     * The user chose a folder: keep the permission, forget the old one, scan everything. Reading
     * and writing: the pull from the NAS writes into it (DESIGN.md §4.4); the app itself never
     * changes a music file.
     */
    fun folderChosen(treeUri: Uri) {
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            // A provider that grants reading only: the library works, the pull can't write.
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scope.launch {
            val old = settings.musicFolder.first()
            if (old != null && old != treeUri.toString()) {
                runCatching { resolver.releasePersistableUriPermission(old.toUri(), flags) }
                runCatching {
                    resolver.releasePersistableUriPermission(old.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            settings.setMusicFolder(treeUri.toString())
            scan(regroup = true)
        }
    }

    /** At start and when the app comes back: scan if the last one is a while ago. */
    fun scanIfDue() {
        if (lastScanAt != 0L && SystemClock.elapsedRealtime() - lastScanAt < RESCAN_AFTER_MS) return
        scope.launch { scan() }
    }

    fun rescan() {
        scope.launch { scan(regroup = true) }
    }

    private suspend fun scan(regroup: Boolean = false) = scans.run(regroup)

    private suspend fun scanNow(regroup: Boolean) {
        try {
            val folder = settings.musicFolder.first()
            if (folder == null) {
                _state.value = State.NoFolder
                return
            }
            val uri = folder.toUri()
            if (context.contentResolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission }) {
                _state.value = State.FolderLost
                return
            }
            lastScanAt = SystemClock.elapsedRealtime()
            _state.value = State.Scanning(0, 0)
            val result = scanner.scan(MusicFolder(context.contentResolver, uri), regroup) { done, total ->
                _state.value = State.Scanning(done, total)
            }
            Log.i(
                TAG,
                "scan: ${result.songs} songs, ${result.read} read, ${result.removed} removed, " +
                    "${result.unreadable.size} unreadable; listed in ${result.listMillis} ms, " +
                    "read in ${result.readMillis} ms"
            )
            result.unreadable.forEach { Log.w(TAG, "unreadable: $it") }
            if (result.regrouped) settings.setGroupedAliases(groupedWith)
            if (result.regrouped || !linked) relink()
            _state.value = State.Ready(result)
            if (result.read > 0 || result.removed > 0 || result.regrouped) onChanged()
        } catch (e: Exception) {
            Log.e(TAG, "scan failed", e)
            _state.value = State.Failed(e.words(context))
        }
    }

    /** Plays and playlist songs whose file went and came back, or arrived. */
    private suspend fun relink() {
        val plays = db.statsDao().relinkPlays()
        if (plays > 0) Log.i(TAG, "$plays plays linked to their song again")
        db.statsDao().takeFilesArtists()
        db.statsDao().takeSpotifysLists()
        val songs = db.localPlaylistDao().relink(dao)
        if (songs > 0) Log.i(TAG, "$songs playlist songs linked to their file again")
        linked = true
    }

    private companion object {
        const val TAG = "JcLibrary"
        const val RESCAN_AFTER_MS = 5 * 60 * 1000L
    }
}
