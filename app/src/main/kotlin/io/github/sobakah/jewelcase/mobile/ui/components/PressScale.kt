package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * A tile that gives a little under the finger and springs back when let go (Material 3
 * Expressive's press feedback): pass [interaction] to its `clickable`, and [pressScale] before it.
 */
class PressScale(val interaction: MutableInteractionSource, internal val scale: State<Float>)

@Composable
fun rememberPressScale(): PressScale {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed) PRESSED_SCALE else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "press"
    )
    return remember(interaction, scale) { PressScale(interaction, scale) }
}

fun Modifier.pressScale(press: PressScale): Modifier = graphicsLayer {
    val scale = press.scale.value
    scaleX = scale
    scaleY = scale
}

private const val PRESSED_SCALE = 0.94f
