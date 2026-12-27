package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import io.github.sobakah.jewelcase.mobile.ui.components.animationsOff
import io.github.sobakah.jewelcase.mobile.ui.components.steadyFrames

/**
 * Where the light that runs along a player's progress line is while the song waits for Spotify,
 * 0 to 1; read it only while drawing. With *Remove animations* it stands still in the middle.
 */
@Composable
internal fun rememberWaitingSweep(waiting: Boolean): () -> Float {
    val at = remember { mutableFloatStateOf(STILL) }
    val animationsOff = animationsOff()
    LaunchedEffect(waiting, animationsOff) {
        at.floatValue = STILL
        if (!waiting || animationsOff) return@LaunchedEffect
        val start = withFrameMillis { it }
        steadyFrames { at.floatValue = ((it - start) % SWEEP_MS) / SWEEP_MS.toFloat() }
    }
    return at::floatValue
}

/** The light at [at] (0 to 1) on the line from [from] to [to] at height [y]. */
internal fun DrawScope.drawWaitingSweep(color: Color, from: Float, to: Float, y: Float, stroke: Float, at: Float) {
    val length = (to - from) * SWEEP_LENGTH
    val head = from + (to - from + length) * at
    val start = (head - length).coerceAtLeast(from)
    val end = head.coerceAtMost(to)
    if (end > start) drawLine(color, Offset(start, y), Offset(end, y), stroke, StrokeCap.Round)
}

private const val SWEEP_MS = 1_600L
private const val SWEEP_LENGTH = 0.35f
private const val STILL = 0.5f
