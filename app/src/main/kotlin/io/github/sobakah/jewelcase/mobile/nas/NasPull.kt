package io.github.sobakah.jewelcase.mobile.nas

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.settings.NasSettings
import io.github.sobakah.jewelcase.mobile.settings.Settings
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val running = Mutex()
    private val record = PulledFiles(java.io.File(context.filesDir, "nas-pulled.json"))

    /** Files the pull wrote and the NAS no longer has (from the last check or pull). */
    private val _gone = MutableStateFlow<List<String>>(emptyList())
    val gone: StateFlow<List<String>> = _gone.asStateFlow()

    private class Why(message: String) : IOException(message)

    /** The WebDAV client for the settings (with the saved password unless [password] is given). */
    fun dav(nas: NasSettings, password: String? = null) =
        WebDav(nas.address, nas.user, password ?: this.password.load().orEmpty(), nas.certificates)

    /** Whether the server answers with these settings: `null`, or why not. */
    suspend fun test(nas: NasSettings, password: String?): String? = withContext(Dispatchers.IO) {
        try {
            val dav = dav(nas, password)
            dav.check(nas.musicFolder)
            dav.check(nas.syncFolder)
            null
        } catch (e: IOException) {
            e.message ?: e.javaClass.simpleName
        }
    }

    /** Android 17 asks before an app reaches the home network (the NAS); earlier ones don't. */
    @android.annotation.SuppressLint("InlinedApi") // only read from Android 17 on
    fun hasLocalNetwork(): Boolean = Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK ||
        context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** The music folder with the permission to write it (chosen again since the pull exists). */
    suspend fun canWriteFolder(): Boolean {
        val folder = settings.musicFolder.first()?.toUri() ?: return false
        return context.contentResolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }
    }

    private suspend fun puller(): Puller {
        val nas = settings.nas.first() ?: throw Why("No NAS is set up")
        val folder = settings.musicFolder.first()?.toUri() ?: throw Why("Choose the music folder first")
        if (!canWriteFolder()) throw Why("Choose the music folder again so the pull may write into it")
        val free = context.getExternalFilesDir(null) ?: context.filesDir
        return Puller(
            NasLibrary(dav(nas), nas.musicFolder),
            SafPullTarget(context.contentResolver, folder, free),
            record
        )
    }

    /** Lists the NAS and the phone: what a pull would do. */
    fun check() {
        scope.launch {
            if (running.isLocked) return@launch
            running.withLock {
                _state.value = State.Checking
                _state.value = withContext(Dispatchers.IO) {
                    try {
                        val plan = puller().plan()
                        _gone.value = plan.gone
                        State.Ready(plan)
                    } catch (e: IOException) {
                        Log.w(TAG, "check failed", e)
                        State.Failed(e.message ?: e.javaClass.simpleName)
                    } catch (e: SecurityException) {
                        State.Failed(e.message ?: e.javaClass.simpleName)
                    }
                }
            }
        }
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
            _state.value = State.Failed("Android didn't start the pull")
        } else {
            _state.value = State.Pulling(Puller.Progress(0, plan.bytes, 0, plan.download.size, null))
        }
    }

    /** Stops the pull; what's downloaded stays and the next pull goes on from there. */
    fun stop() {
        // Before cancelling: the job's onStopJob reads it to decide on a restart.
        PullJobService.stopRequested = true
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        stopped()
    }

    /** The job's work: a fresh plan (the NAS may have changed since the check), then the pull. */
    suspend fun runInJob(progress: (Puller.Progress) -> Unit): State = running.withLock {
        val end = withContext(Dispatchers.IO) {
            try {
                val puller = puller()
                val plan = puller.plan()
                val result = puller.run(plan) { p ->
                    _state.value = State.Pulling(p)
                    progress(p)
                }
                _gone.value = plan.gone
                settings.setLastPull(System.currentTimeMillis())
                State.Done(result, plan)
            } catch (e: Puller.NoRoom) {
                State.NoRoom(e.needed, e.free)
            } catch (e: IOException) {
                Log.w(TAG, "pull failed", e)
                State.Failed(e.message ?: e.javaClass.simpleName)
            } catch (e: SecurityException) {
                State.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
        _state.value = end
        library.rescan()
        end
    }

    /** The job was stopped (by Stop, or by Android): back to what's known. */
    fun stopped() {
        if (_state.value is State.Pulling) _state.value = State.Idle
    }

    /** Deletes the copies of files gone from the NAS (the user agreed). */
    fun deleteGone() {
        val paths = _gone.value
        scope.launch {
            running.withLock {
                withContext(Dispatchers.IO) {
                    try {
                        puller().deleteGone(paths)
                        _gone.value = emptyList()
                    } catch (e: IOException) {
                        _state.value = State.Failed(e.message ?: e.javaClass.simpleName)
                    } catch (e: SecurityException) {
                        _state.value = State.Failed(e.message ?: e.javaClass.simpleName)
                    }
                }
                library.rescan()
            }
        }
    }

    companion object {
        private const val TAG = "JcNasPull"
        const val JOB_ID = 4701

        /** Android 17: below it the permission doesn't exist, and the app has the network anyway. */
        const val LOCAL_NETWORK_SDK = 37
    }
}
