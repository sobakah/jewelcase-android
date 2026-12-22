package io.github.sobakah.jewelcase.mobile.sync

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.words
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * When the desktop sync runs (docs/SYNC.md): when the app comes to the foreground (at most every
 * five minutes), when it goes to the background, and *Sync Now*; with a folder chosen in
 * Settings → Sync, or through the NAS's sync folder. Its state is what Settings shows.
 */
class SyncController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: Settings,
    private val db: LibraryDatabase,
    private val covers: io.github.sobakah.jewelcase.mobile.library.PlaylistCovers? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The NAS's sync folder, when Settings → Sync has *Through the NAS* (DESIGN.md §4.4). */
    private val nasFolder: suspend () -> SyncFolder? = { null }
) {
    sealed interface State {
        data object Idle : State
        data object Syncing : State
        data class Done(val devices: List<DesktopSync.Device>, val skipped: List<String>) : State {
            val synced: List<String> get() = devices.filter { it.synced }.map { it.name }
        }
        data class Failed(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val store = RoomSyncStore(db, settings)
    private val running = Mutex()
    private var lastRun = 0L

    /** The other devices found at the last sync, newest first, each synced once switched on. */
    val devices: Flow<List<DesktopSync.Device>> = combine(settings.syncDevices, settings.syncOn) { json, on ->
        decode(json).map { it.copy(synced = on != null && it.id in on) }
    }

    init {
        scope.launch { startOptIn() }
    }

    /** The devices known before opt-in stay synced (Settings.startSyncOptIn). */
    private suspend fun startOptIn() {
        settings.startSyncOptIn(decode(settings.syncDevices.first()).mapTo(HashSet()) { it.id })
    }

    /** Turns syncing with [device] on (and syncs, to read it now) or off. */
    fun setSynced(device: String, on: Boolean) {
        scope.launch {
            settings.setSyncOn(device, on, known = decode(settings.syncDevices.first()).mapTo(HashSet()) { it.id })
            if (on) syncNow()
        }
    }

    /**
     * The foreground's sync: at once when another device's file changed since the last sync (the
     * desktop wrote over USB, say), else at most every five minutes.
     */
    fun syncIfDue() {
        scope.launch {
            if (clock() - lastRun >= DUE_MS || othersChanged()) syncNow()
        }
    }

    /** After the phone was unplugged (from the computer, maybe): a sync if the desktop wrote meanwhile. */
    fun syncAfterUnplugging() {
        scope.launch {
            delay(UNPLUGGED_SETTLE_MS)
            if (othersChanged()) syncNow()
        }
    }

    /** Where the sync files are: the NAS's folder, or the one chosen on the phone. */
    private suspend fun folder(): SyncFolder? {
        if (settings.syncThroughNas.first()) return nasFolder()
        val tree = settings.syncFolder.first()?.toUri() ?: return null
        return SafSyncFolder(context.contentResolver, tree)
    }

    /** One look at the folder's dates (nothing read): did another device's file change? */
    private suspend fun othersChanged(): Boolean {
        val now = try {
            (folder() ?: return false).dates()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false // the sync itself says why
        }
        return othersChanged(decodeDates(settings.syncSeen.first()), now, SyncFile.fileName(device()))
    }

    /** [done] gets how it went (the Library's menu says so). */
    fun syncNow(done: (State) -> Unit = {}) {
        scope.launch {
            running.withLock {
                _state.value = try {
                    val sync = folder() ?: return@launch
                    lastRun = clock()
                    _state.value = State.Syncing
                    val name = context.getString(R.string.sync_device_name)
                    // The dates before reading: a file written during the sync counts as unread.
                    val seen = runCatching { sync.dates() }.getOrNull()
                    startOptIn()
                    val on = settings.syncOn.first().orEmpty()
                    val result = DesktopSync(store, device(), name).sync(sync) { it in on }
                    settings.setLastSync(clock())
                    settings.setSyncDevices(encode(result.devices))
                    seen?.let { settings.setSyncSeen(encodeDates(it)) }
                    // A playlist the sync deleted leaves its cover.
                    covers?.prune(db.localPlaylistDao().coversInUse())
                    State.Done(result.devices, result.skipped)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Not only IOExceptions: the folder's permission may be gone, and what a
                    // document provider throws can be anything.
                    State.Failed(e.words(context))
                }
                Log.i("JcSync", "sync: ${_state.value}")
                done(_state.value)
            }
        }
    }

    /** The folder chosen in Settings (kept with its permission). */
    fun folderChosen(tree: Uri) {
        context.contentResolver.takePersistableUriPermission(
            tree,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        scope.launch {
            settings.setSyncFolder(tree.toString())
            syncNow()
        }
    }

    private suspend fun device(): String = settings.syncDevice.first() ?: UUID.randomUUID().toString().also {
        settings.setSyncDevice(it)
    }

    private companion object {
        const val DUE_MS = 5 * 60 * 1000L
        const val UNPLUGGED_SETTLE_MS = 3_000L

        fun encodeDates(dates: Map<String, Long>) = JSONObject(dates as Map<*, *>).toString()

        fun decodeDates(json: String?): Map<String, Long> = try {
            val o = JSONObject(json ?: return emptyMap())
            o.keys().asSequence().associateWith { o.getLong(it) }
        } catch (_: JSONException) {
            emptyMap()
        }

        fun encode(devices: List<DesktopSync.Device>) = JSONArray(
            devices.map { JSONObject().put("id", it.id).put("name", it.name).put("written", it.written) }
        ).toString()

        fun decode(json: String?): List<DesktopSync.Device> = try {
            val array = JSONArray(json ?: return emptyList())
            (0 until array.length()).map { i ->
                val d = array.getJSONObject(i)
                DesktopSync.Device(d.getString("id"), d.getString("name"), d.getLong("written"), synced = true)
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }
}
