package io.github.sobakah.jewelcase.mobile.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.spotify.AppRemoteSpike

/** Phase 0's App Remote spike: connect, a list of songs, the commands, and the log. */
@Composable
fun AppRemotePanel(viewModel: PlaylistsViewModel, modifier: Modifier = Modifier) {
    val remote = viewModel.remote
    val connection by remote.connection.collectAsStateWithLifecycle()
    val nowPlaying by remote.nowPlaying.collectAsStateWithLifecycle()
    val log by remote.log.collectAsStateWithLifecycle()
    var songs by rememberSaveable { mutableStateOf("") }
    var handOver by rememberSaveable { mutableStateOf(remote.handOver) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.remote_title), style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when (val c = connection) {
                    AppRemoteSpike.Connection.Disconnected -> stringResource(R.string.remote_disconnected)
                    AppRemoteSpike.Connection.Connecting -> stringResource(R.string.remote_connecting)
                    AppRemoteSpike.Connection.Connected -> stringResource(R.string.remote_connected)
                    is AppRemoteSpike.Connection.Failed -> stringResource(R.string.remote_failed, c.reason)
                },
                modifier = Modifier.weight(1f)
            )
            if (connection == AppRemoteSpike.Connection.Connected) {
                OutlinedButton(onClick = remote::disconnect) { Text(stringResource(R.string.remote_disconnect)) }
            } else {
                Button(onClick = viewModel::connectRemote) { Text(stringResource(R.string.remote_connect)) }
            }
        }
        OutlinedTextField(
            value = songs,
            onValueChange = { songs = it },
            label = { Text(stringResource(R.string.remote_songs_label)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { remote.start(songs.lines()) }) { Text(stringResource(R.string.remote_play_list)) }
            FilledTonalButton(onClick = remote::pause) { Text(stringResource(R.string.remote_pause)) }
            FilledTonalButton(onClick = remote::resume) { Text(stringResource(R.string.remote_resume)) }
            FilledTonalButton(onClick = remote::nearEnd) { Text(stringResource(R.string.remote_near_end)) }
            FilledTonalButton(onClick = remote::queueNext) { Text(stringResource(R.string.remote_queue_next)) }
            FilledTonalButton(onClick = remote::skip) { Text(stringResource(R.string.remote_skip)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.remote_hand_over), modifier = Modifier.weight(1f))
            Switch(checked = handOver, onCheckedChange = {
                handOver = it
                remote.handOver = it
            })
        }
        nowPlaying?.let {
            Text(
                stringResource(
                    R.string.remote_now_playing,
                    it.title,
                    it.artist,
                    it.positionMs / 1000,
                    it.durationMs / 1000
                ) + (if (it.paused) " " + stringResource(R.string.remote_paused) else "") +
                    (if (it.ours) " " + stringResource(R.string.remote_ours) else ""),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        val listState = rememberLazyListState()
        LaunchedEffect(log.size) { if (log.isNotEmpty()) listState.scrollToItem(log.size - 1) }
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(log) { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
