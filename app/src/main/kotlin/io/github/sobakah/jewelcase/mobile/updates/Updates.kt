package io.github.sobakah.jewelcase.mobile.updates

import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.plainMessage
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** What the check for updates keeps between starts (Settings). */
interface UpdateMemory {
    /** *Check for Updates* is on. */
    val checks: Flow<Boolean>

    /** When GitHub last answered (Unix ms, 0: never), and the latest release it told of. */
    suspend fun answer(): Pair<Long, String?>

    /** GitHub answered [at]; [answer] null: without a release to tell of (the one known stays). */
    suspend fun keep(at: Long, answer: String?)

    val skipped: Flow<String?>

    suspend fun skip(version: String)
}

/** An update that failed for what isn't Android's refusal nor the network: [why]. */
private fun failed(why: String) =
    WordedException(R.string.update_error_failed, why, message = "The update failed: $why")

/** Puts an APK in the place of the installed app (ApkInstaller). */
interface Installer {
    /** The user said no to Android's question. */
    class Declined : IOException("The installation was declined")

    companion object {
        /** Android didn't take the APK: [why], in its own words. */
        fun refused(why: String): IOException =
            WordedException(R.string.update_error_refused, why, message = "Android didn't install the update: $why")

        /**
         * A call to Android's installer, which refuses in several ways that aren't IOExceptions
         * (SecurityException, IllegalStateException…): those become [refused].
         */
        inline fun <T> android(call: () -> T): T = try {
            call()
        } catch (e: RuntimeException) {
            throw refused(plainMessage(e))
        }
    }

    /**
     * [write] writes the APK of [size] bytes (blocking, off the main thread), then [ready] is
     * told and Android installs it. Returning means it's installed, but installing ends the
     * app, so usually nothing comes back. Throws [Declined], or why it didn't work: Android's
     * refusals as [refused], what [write] throws as it comes.
     */
    suspend fun install(size: Long, write: (OutputStream) -> Unit, ready: () -> Unit)
}

/**
 * Newer releases of the app itself (DESIGN.md §3.3): asked for when the app comes to the
 * foreground, at most twice a day, offered in a banner and Settings → About, and installed only
 * when the user says so. [scope] runs on the main thread.
 */
class Updates(
    private val scope: CoroutineScope,
    private val github: GitHubReleases,
    private val memory: UpdateMemory,
    private val installer: Installer,
    private val installed: Version?,
    supported: Boolean,
    private val words: (Throwable) -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {}
) {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State

        /** [problem]: why installing it didn't work just now. */
        data class Available(val release: Release, val problem: String? = null) : State
        data class Downloading(val release: Release, val done: Long) : State
        data class Installing(val release: Release) : State
        data class Failed(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * Whether this copy updates itself: a release build does. A debug build has another package
     * and key, so a release can't replace it; it does only with a stand-in server.
     */
    private val _supported = MutableStateFlow(supported)
    val supported: StateFlow<Boolean> = _supported.asStateFlow()

    /** Put off with *Later*, until the app starts anew. */
    private val later = MutableStateFlow<Version?>(null)

    /** The release the banner offers: not put off, not skipped, and only with *Check for Updates* on. */
    val offered: Flow<Release?> =
        combine(state, later, memory.skipped, memory.checks) { state, later, skipped, checks ->
            (state as? State.Available)?.release
                ?.takeIf { checks && it.version != later && it.version.toString() != skipped }
        }

    private var asking = false
    private var installing: Job? = null

    /** The app came to the foreground: what's known is offered, GitHub asked when it's time. */
    fun checkIfDue() {
        if (!_supported.value) return
        scope.launch {
            if (!memory.checks.first()) return@launch
            val (at, answer) = memory.answer()
            if (_state.value == State.Idle && answer != null) {
                // Kept by another version of the app maybe: unreadable is as good as none.
                runCatching { newer(answer) }.getOrNull()?.let { _state.value = State.Available(it) }
            }
            if (now() - at !in 0 until CHECK_EVERY_MS) ask()
        }
    }

    /** Asked for in Settings. */
    fun check() {
        if (!_supported.value || busy()) return
        _state.value = State.Checking
        scope.launch { ask() }
    }

    private fun busy() = _state.value.let { it is State.Downloading || it is State.Installing }

    private suspend fun ask() {
        // One that runs already shows its answer for both.
        if (asking) return
        asking = true
        val found = try {
            val answer = withContext(Dispatchers.IO) { github.latest() }
            val release = newer(answer)
            memory.keep(now(), answer)
            log(release?.let { "${it.version} is available" } ?: "up to date")
            release?.let { State.Available(it) } ?: State.UpToDate
        } catch (e: IOException) {
            log("no check for updates: ${e.message}")
            // A refusal is an answer too: not asked again each time the app is opened.
            if (e is GitHubRefused) memory.keep(now(), null)
            State.Failed(words(e))
        } finally {
            asking = false
        }
        // A check by itself that failed doesn't hide the release known; a download goes on.
        if (busy() || (found is State.Failed && _state.value is State.Available)) return
        _state.value = found
    }

    /** The release in GitHub's answer, when it's newer than this app and can be installed. */
    private fun newer(answer: String): Release? {
        val json = try {
            JSONObject(answer)
        } catch (e: JSONException) {
            throw WordedException(
                R.string.error_unreadable,
                "GitHub",
                message = "GitHub's answer couldn't be read",
                cause = e
            )
        }
        return Release.parse(json)?.takeIf { installed != null && it.version > installed }
    }

    /** Downloads the release offered and hands it to Android, which asks once more. */
    fun install() {
        val release = (_state.value as? State.Available)?.release ?: return
        _state.value = State.Downloading(release, 0)
        installing = scope.launch {
            _state.value = try {
                installer.install(
                    release.apk.size,
                    write = { out ->
                        github.download(release.apk, out) { done ->
                            if (!isActive) throw CancellationException()
                            _state.value = State.Downloading(release, done)
                        }
                    },
                    ready = { _state.value = State.Installing(release) }
                )
                State.UpToDate
            } catch (_: Installer.Declined) {
                State.Available(release)
            } catch (e: IOException) {
                // Cancelled while it waited for the network: the connection broken off, no problem.
                if (isActive) log("the update failed: ${e.message}")
                State.Available(release, if (isActive) words(e) else null)
            } catch (_: CancellationException) {
                State.Available(release)
            } catch (e: RuntimeException) {
                // Not Android's refusal (the installer words those): a mistake of the app's own.
                log("the update failed: $e")
                State.Available(release, words(failed(plainMessage(e))))
            }
        }
    }

    /** Stops the download, or the waiting for Android's question. */
    fun cancel() {
        installing?.cancel()
        github.cancelDownload()
    }

    /** *Later*: not offered by itself until the app starts anew. */
    fun later() {
        later.value = (_state.value as? State.Available)?.release?.version ?: return
    }

    /** *Skip This Version*: only Settings still has it. */
    fun skip() {
        val version = (_state.value as? State.Available)?.release?.version ?: return
        later.value = version
        scope.launch { memory.skip(version.toString()) }
    }

    /** Debug builds only: releases at a stand-in server (CLAUDE.md, Testing). */
    fun useStandIn(base: String) {
        github.base = base
        _supported.value = true
    }

    companion object {
        /** Twice a day, as Jewelcase. */
        const val CHECK_EVERY_MS = 12 * 3_600_000L
    }
}
