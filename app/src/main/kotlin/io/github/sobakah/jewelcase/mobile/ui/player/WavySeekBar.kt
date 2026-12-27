package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.ui.components.animationsOff
import io.github.sobakah.jewelcase.mobile.ui.components.steadyFrameRate
import io.github.sobakah.jewelcase.mobile.ui.components.steadyFrames
import kotlin.math.PI
import kotlin.math.sin

/**
 * The player's seek bar (DESIGN.md §7.3): a `Slider` whose played part is a wave while the song
 * plays and flattens when it pauses, as in Android's own media controls. Material3 1.5's wavy
 * component (`LinearWavyProgressIndicator`) shows progress only, it can't be dragged. With the
 * system's *Remove animations* the wave stands still. While the song is [waiting] for Spotify, a
 * light runs along the part not played yet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WavySeekBar(
    state: SliderState,
    playing: Boolean,
    waiting: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animationsOff = animationsOff()
    val amplitude by animateFloatAsState(
        if (playing) 1f else 0f,
        MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "wave"
    )
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing, animationsOff) {
        if (!playing || animationsOff) return@LaunchedEffect
        val start = withFrameMillis { it } - (phase / TWO_PI * WAVE_PERIOD_MS).toLong()
        // About 30 frames a second (steadyFrames), not the display's 60 to 120.
        steadyFrames { phase = ((it - start) % WAVE_PERIOD_MS) / WAVE_PERIOD_MS.toFloat() * TWO_PI }
    }
    val sweep = rememberWaitingSweep(waiting)
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.secondaryContainer
    Slider(
        state = state,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier,
        track = { sliderState ->
            Canvas(Modifier.fillMaxWidth().height(16.dp).steadyFrameRate().graphicsLayer()) {
                val stroke = 4.dp.toPx()
                val y = size.height / 2
                val end = size.width * sliderState.coercedValueAsFraction
                val height = 3.dp.toPx() * amplitude
                val wavelength = 30.dp.toPx()
                val path = Path()
                var x = 0f
                path.moveTo(x, y + height * sin(-phase))
                while (x < end) {
                    x = minOf(x + 2f, end)
                    path.lineTo(x, y + height * sin(x / wavelength * TWO_PI - phase))
                }
                if (end > 0f) drawPath(path, active, style = Stroke(stroke, cap = StrokeCap.Round))
                // A gap either side of the thumb, as Material's own track has.
                val gap = 8.dp.toPx()
                if (end + gap < size.width) {
                    drawLine(inactive, Offset(end + gap, y), Offset(size.width, y), stroke, StrokeCap.Round)
                    if (waiting) drawWaitingSweep(active, end + gap, size.width, y, stroke, sweep())
                }
            }
        }
    )
}

private const val TWO_PI = (2 * PI).toFloat()
private const val WAVE_PERIOD_MS = 2_000L
