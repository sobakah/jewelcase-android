package io.github.sobakah.jewelcase.mobile.nas

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The pull's state as Settings → NAS shows it. A stop comes from the main thread while the
 * download's thread may still report progress for a moment (cancelling a coroutine doesn't
 * stop it at once): progress after a stop is dropped until the next pull starts, so the row
 * doesn't stay at *Stop the Pull* with nothing running.
 */
class PullStatus {
    private val _state = MutableStateFlow<NasPull.State>(NasPull.State.Idle)
    val state: StateFlow<NasPull.State> = _state.asStateFlow()
    private var stopped = false

    /** Anything but progress: checking, a plan, the end, an error. */
    @Synchronized
    fun set(state: NasPull.State) {
        _state.value = state
    }

    /** A pull starts (from Settings, or Android starting the job again): progress counts again. */
    @Synchronized
    fun started(progress: Puller.Progress) {
        stopped = false
        _state.value = NasPull.State.Pulling(progress)
    }

    /** The pull's end: shown unless it was stopped meanwhile. */
    @Synchronized
    fun finished(end: NasPull.State) {
        if (!stopped) _state.value = end
    }

    @Synchronized
    fun progress(progress: Puller.Progress) {
        if (!stopped) _state.value = NasPull.State.Pulling(progress)
    }

    /** The pull was stopped (by Stop, or by Android): back to what's known. */
    @Synchronized
    fun stopped() {
        stopped = true
        if (_state.value is NasPull.State.Pulling) _state.value = NasPull.State.Idle
    }
}
