package io.github.sobakah.jewelcase.mobile.ui.components

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.preferredFrameRate
import kotlinx.coroutines.delay

/**
 * Frames for a slow, endless motion (the play button's turn, the seek bar's wave): about 30 a
 * second instead of the display's 60 to 120. Each frame draws the whole window again, so while
 * music plays these motions were most of what the app cost with the screen on (DESIGN.md §9).
 * [onFrame] gets the frame's time in milliseconds; runs until cancelled.
 */
suspend fun steadyFrames(onFrame: (Long) -> Unit) {
    while (true) {
        withFrameMillis(onFrame)
        // From the clock, not the frame's time, which lags by the frame's work: as the
        // position's ticks do, so both wake together.
        delay(FrameGrid.untilNext(SystemClock.uptimeMillis()))
    }
}

/**
 * Asks the display for the steady motions' rate while what's below moves (its graphics layers:
 * put it before one): the phone's display can then refresh at 30 Hz instead of 120 while only
 * they move. A wish; anything faster on screen wins.
 */
fun Modifier.steadyFrameRate(): Modifier = preferredFrameRate(1000f / FrameGrid.STEP_MS)

/**
 * A grid of steps of 33 ms on `SystemClock.uptimeMillis`, shared by everything that changes
 * the screen steadily while music plays: the steady motions and the play position's ticks wake
 * just before the same step and draw in one frame, not each in a frame of its own.
 */
object FrameGrid {
    const val STEP_MS = 33L

    /** Waking a little before the step, so its frame is the first one after it. */
    private const val EARLY_MS = 8L

    /** How long from [now] to just before the next step that is a multiple of [steps] steps. */
    fun untilNext(now: Long, steps: Int = 1): Long {
        val every = STEP_MS * steps
        // A time up to EARLY_MS before a step counts as that step's, so it aims at the one after.
        val next = ((now + EARLY_MS) / every + 1) * every
        return (next - now - EARLY_MS).coerceAtLeast(0)
    }
}

/** *Remove animations* (or the developer options) switched the phone's animations off. */
@Composable
fun animationsOff(): Boolean {
    val context = LocalContext.current
    return remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
