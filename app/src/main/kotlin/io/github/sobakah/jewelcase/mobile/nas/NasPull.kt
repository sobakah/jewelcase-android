package io.github.sobakah.jewelcase.mobile.nas

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.settings.NasSettings
import io.github.sobakah.jewelcase.mobile.settings.Settings
import io.github.sobakah.jewelcase.mobile.words
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The pull from the NAS (DESIGN.md §4.4): *Check* lists what's new, *Pull* runs it as a
 * user-initiated data transfer job (PullJobService: it goes on when the app is left, with its
 * notification), then the library scans. Its state is what Settings → NAS shows.
 */
class NasPull(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: Settings,
    val password: NasPassword,
    private val library: Library
) {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class Ready(val plan: PullPlan) : State
        data class Pulling(val progress: Puller.Progress) : State
        data class Done(val result: Puller.Result, val plan: PullPlan) : State
        data class NoRoom(val needed: Long, val free: Long) : State
        data class Failed(val reason: String) : State
    }

    private val status = PullStatus()
    val state: StateFlow<State> = status.state
    private val running = Mutex()
    private val record = PulledFiles(File(context.filesDir, "nas-pulled.json"))

    /** Files the pull wrote and the NAS no longer has (from the last check or pull). */
    private val _gone = MutableStateFlow<List<String>>(emptyList())
    val gone: StateFlow<List<String>> = _gone.asStateFlow()

    /** The last client made: its connection to the NAS stays open for a while. */
    private var client: Pair<List<String?>, WebDav>? = null

    /** The WebDAV client for the settings (with the saved password unless [password] is given). Not on the main thread. */
    @Synchronized
    fun dav(nas: NasSettings, password: String? = null): WebDav {
        val login = listOf(nas.address, nas.user, password ?: this.password.load().orEmpty(), nas.certificates)
        client?.let { (made, dav) -> if (made == login) return dav }
        return WebDav(nas.address, nas.user, login[2]!!, nas.certificates).also { client = login to it }
    }

    /** Whether the server answers with these settings: `null`, or why not. */
    suspend fun test(nas: NasSettings, password: String?): String? {
        val tested = orFailed {
            val dav = dav(nas, password)
            dav.check(nas.musicFolder)
            dav.check(nas.syncFolder)
            State.Idle
        }
        return (tested as? State.Failed)?.reason
    }

    /**
     * How [work] ended, or why it failed. Not only IOExceptions: the folder's permission may be
     * gone, and what a document provider throws can be anything.
     */
    private suspend fun orFailed(work: suspend () -> State): State = withContext(Dispatchers.IO) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Puller.NoRoom) {
            State.NoRoom(e.needed, e.free)
        } catch (e: Exception) {
            Log.w(TAG, "failed", e)
            State.Failed(e.words(context))
        }
    }

    /** Android 17 asks before an app reaches the home network (the NAS); earlier ones don't. */
    @android.annotation.SuppressLint("InlinedApi") // only read from Android 17 on
    fun hasLocalNetwork(): Boolean = Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK ||
        context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** The music folder with the permission to write it (chosen again since the pull exists). */
    fun canWriteFolder(): Flow<Boolean> = settings.musicFolder.map { folder ->
        context.contentResolver.persistedUriPermissions.any { it.uri == folder?.toUri() && it.isWritePermission }
    }

    private suspend fun puller(): Puller {
        val nas = settings.nas.first()
            ?: throw WordedException(R.string.nas_error_not_set_up, message = "No NAS is set up")
        val folder = settings.musicFolder.first()?.toUri()
            ?: throw WordedException(R.string.nas_error_no_folder, message = "No music folder is chosen")
        if (!canWriteFolder().first()) {
            throw WordedException(R.string.settings_nas_folder_write_body, message = "The music folder isn't writable")
        }
        val free = folderOnVolume(
            DocumentsContract.getTreeDocumentId(folder),
            context.getExternalFilesDirs(null).filterNotNull()
        ) ?: context.filesDir
        return Puller(
            NasLibrary(dav(nas), nas.musicFolder),
            SafPullTarget(context.contentResolver, folder, free),
            record,
            words = { it.words(context) },
            excluded = ExcludedFolders(settings.nasExcluded.first())
        ) { Log.i(TAG, it) }
    }

    /** The folders in [folder] of the NAS's music folder (empty: the music folder itself), by name. */
    suspend fun folders(folder: String): List<String> = withContext(Dispatchers.IO) {
        val nas = settings.nas.first()
            ?: throw WordedException(R.string.nas_error_not_set_up, message = "No NAS is set up")
        dav(nas).list(if (folder.isEmpty()) nas.musicFolder else "${nas.musicFolder}/$folder")
            .filter { it.folder && !it.path.startsWith(".") }
            .map { it.path }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    /** The folders the pull leaves out; what a check found with others before is looked at anew. */
    fun exclude(folders: Set<String>) {
        scope.launch {
            settings.setNasExcluded(folders)
            val excluded = ExcludedFolders(folders)
            _gone.update { gone -> gone.filterNot(excluded::has) }
            if (state.value !is State.Idle && state.value !is State.Pulling) check()
        }
    }

    /** Lists the NAS and the phone: what a pull would do. */
    fun check() {
        scope.launch {
            if (running.isLocked) return@launch
            running.withLock {
                status.set(State.Checking)
                status.set(
                    orFailed {
                        val plan = puller().plan()
                        _gone.value = plan.gone
                        State.Ready(plan)
                    }
                )
            }
        }
    }

    /**
     * The user's answer about the files of their own [plan] would replace. It's kept, since the
     * job plans anew. Returns what's there to pull with it, which is shown too (null: nothing).
     */
    suspend fun answer(plan: PullPlan, replace: Boolean): State.Ready? {
        try {
            withContext(Dispatchers.IO) { record.answer(plan.differ, replace) }
        } catch (e: IOException) {
            Log.w(TAG, "the answers can't be saved", e)
            status.set(State.Failed(e.words(context)))
            return null
        }
        val ready = State.Ready(plan.answered(replace))
        status.set(ready)
        return ready.takeIf { PullRow.tap(it) == PullRow.Tap.START }
    }

    /** Starts the pull as a user-initiated job (only while the app is visible: from Settings). */
    fun start(plan: PullPlan) {
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, PullJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setEstimatedNetworkBytes(plan.bytes, 0)
            .build()
        val scheduled = context.getSystemService(JobScheduler::class.java).schedule(job)
        if (scheduled != JobScheduler.RESULT_SUCCESS) {
            status.set(State.Failed(context.getString(R.string.nas_error_not_started)))
        } else {
            status.started(Puller.Progress(0, plan.bytes, 0, plan.download.size, null))
        }
    }

    /** Stops the pull; what's downloaded stays and the next pull goes on from there. */
    fun stop() {
        // Before cancelling: the job's onStopJob reads it to decide on a restart.
        PullJobService.stopRequested = true
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        stopped()
        scope.launch(Dispatchers.IO) {
            try {
                record.forgetReplacing()
            } catch (e: IOException) {
                Log.w(TAG, "the answers can't be saved", e)
            }
        }
    }

    /** The job's work: a fresh plan (the NAS may have changed since the check), then the pull. */
    suspend fun runInJob(progress: (Puller.Progress) -> Unit): State = running.withLock {
        val end = try {
            orFailed {
                val puller = puller()
                val plan = puller.plan()
                status.started(Puller.Progress(0, plan.bytes, 0, plan.download.size, null))
                val result = puller.run(plan) { p ->
                    status.progress(p)
                    progress(p)
                }
                _gone.value = plan.gone
                settings.setLastPull(System.currentTimeMillis())
                State.Done(result, plan)
            }
        } catch (e: CancellationException) {
            // Stopped: what's pulled so far goes into the library too.
            status.stopped()
            library.rescan()
            throw e
        }
        status.finished(end)
        library.rescan()
        end
    }

    /** The job was stopped (by Stop, or by Android): back to what's known. */
    fun stopped() = status.stopped()

    /** Deletes the copies of files gone from the NAS (the user agreed). */
    fun deleteGone() {
        val paths = _gone.value
        scope.launch {
            running.withLock {
                val deleted = orFailed {
                    puller().deleteGone(paths)
                    _gone.value = emptyList()
                    State.Idle
                }
                if (deleted is State.Failed) status.set(deleted)
                library.rescan()
            }
        }
    }

    companion object {
        private const val TAG = "JcNasPull"
        const val JOB_ID = 4701

        /** Android 17: below it the permission doesn't exist, and the app has the network anyway. */
        const val LOCAL_NETWORK_SDK = 37

        /**
         * Which of the app's own folders ([ours], one on each storage, the phone's own first) is on
         * the storage of the folder with this tree document ID ("primary:Music", "1A2B-3C4D:Music"
         * on an SD card); the phone's own when it can't be told.
         */
        fun folderOnVolume(treeId: String, ours: List<File>): File? {
            val volume = treeId.substringBefore(':')
            return ours.firstOrNull { it.path.startsWith("/storage/$volume/") } ?: ours.firstOrNull()
        }
    }
}
