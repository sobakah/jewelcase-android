package io.github.sobakah.jewelcase.mobile.ui.player

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.graphics.shapes.Morph
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.ui.components.steadyFrameRate
import io.github.sobakah.jewelcase.mobile.ui.components.steadyFrames

/**
 * Play/pause with a shape that morphs (DESIGN.md §7.1): a circle while paused, Material's
 * nine-sided cookie while playing, turning slowly (standing still with *Remove animations*);
 * it shrinks a little while pressed, and ticks on each press. The same in both players.
 * `MaterialShapes` and `Morph.toPath` are `ExperimentalMaterial3ExpressiveApi` in Material3 1.5.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayPauseButton(
    showsPause: Boolean,
    onClick: () -> Unit,
    size: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary
) {
    val context = LocalContext.current
    val animationsOff = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val progress by animateFloatAsState(
        if (showsPause) 1f else 0f,
        MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "play shape"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) PRESSED_SCALE else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "play press"
    )
    // The cookie turns while playing and stops where it is when paused.
    var turn by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(showsPause, animationsOff) {
        if (!showsPause || animationsOff) return@LaunchedEffect
        // On from where it stopped; at about 30 frames a second (steadyFrames).
        val start = withFrameMillis { it } - (turn / 360f * TURN_MS).toLong()
        steadyFrames { turn = ((it - start) % TURN_MS) / TURN_MS.toFloat() * 360f }
    }
    val haptics = LocalHapticFeedback.current
    val path = remember { Path() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(interaction, ripple(), role = Role.Button) {
                haptics.performHapticFeedback(
                    if (showsPause) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                )
                onClick()
            }
    ) {
        // Turned as the layer's property: a frame of the turn redraws nothing (the shape is
        // made again only while it morphs, not 60 to 120 times a second while playing).
        Canvas(Modifier.matchParentSize().steadyFrameRate().graphicsLayer { rotationZ = turn * progress }) {
            path.rewind()
            morph.toPath(progress, path)
            scale(this.size.width, this.size.height, pivot = Offset.Zero) { drawPath(path, container) }
        }
        if (showsPause) {
            Icon(
                painterResource(R.drawable.ic_pause),
                stringResource(R.string.player_pause),
                Modifier.size(iconSize),
                tint = content
            )
        } else {
            Icon(
                painterResource(R.drawable.ic_play_arrow),
                stringResource(R.string.player_play),
                Modifier.size(iconSize),
                tint = content
            )
        }
    }
}

private const val PRESSED_SCALE = 0.9f
private const val TURN_MS = 12_000L
