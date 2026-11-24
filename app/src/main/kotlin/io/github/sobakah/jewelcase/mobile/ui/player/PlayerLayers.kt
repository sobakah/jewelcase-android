package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

/**
 * The growing player's two layers, inside its container (JewelcaseApp): the full player, as
 * tall as the window and cut by the container, fading in from [FADE_START] open over
 * [FADE_LENGTH]; the mini player on top, fading out before it, and gone once the full player
 * shows. Left there unseen it took the taps meant for the full player's top row: *Close
 * Player* opened the player again (seen on the emulator).
 */
@Composable
fun PlayerLayers(
    progress: () -> Float,
    windowHeight: Dp,
    full: @Composable () -> Unit,
    mini: @Composable (Modifier) -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .height(windowHeight)
            .graphicsLayer { alpha = ((progress() - FADE_START) / FADE_LENGTH).coerceIn(0f, 1f) }
    ) { full() }
    if (progress() < FADE_START) {
        mini(Modifier.graphicsLayer { alpha = (1f - progress() / FADE_START).coerceIn(0f, 1f) })
    }
}

/** The full player fades in from this far open, over this much, and the mini player out before it. */
const val FADE_START = 0.15f
private const val FADE_LENGTH = 0.5f
