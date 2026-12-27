package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.ui.components.lasting
import io.github.sobakah.jewelcase.mobile.ui.components.steadyFrameRate
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover

/**
 * Above the navigation bar: cover, title and artist, play/pause, Next, a thin progress line. It grows
 * into the full player (the caller's [modifier] takes the drag; JewelcaseApp).
 */
@Composable
fun MiniPlayer(
    state: PlayerConnection.State,
    /** Where the song is, read only while drawing the progress line. */
    position: () -> Long,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val song = state.current ?: return
    val waiting = lasting(state.waiting)
    val sweep = rememberWaitingSweep(waiting)
    val light = MaterialTheme.colorScheme.primary
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .testTag("mini_player")
            .clickable(onClickLabel = stringResource(R.string.player_open), onClick = onOpen)
    ) {
        Column {
            LinearProgressIndicator(
                progress = { if (state.durationMs > 0) position().toFloat() / state.durationMs else 0f },
                drawStopIndicator = {},
                gapSize = 0.dp,
                modifier = Modifier.fillMaxWidth().height(2.dp).steadyFrameRate().graphicsLayer().drawWithContent {
                    drawContent()
                    if (waiting) drawWaitingSweep(light, 0f, size.width, size.height / 2, size.height, sweep())
                }
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Cover(song.coverKey, RoundedCornerShape(8.dp), Modifier.size(44.dp), imageUrl = song.imageUrl)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    (if (waiting) stringResource(R.string.player_waiting_for_spotify) else song.artist)?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                PlayPauseButton(state.showsPause, state.waiting, onClick = onPlayPause, size = 44.dp, iconSize = 24.dp)
                IconButton(onClick = onNext) {
                    Icon(painterResource(R.drawable.ic_skip_next), stringResource(R.string.player_next))
                }
            }
        }
    }
}
