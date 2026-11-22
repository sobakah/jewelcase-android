package io.github.sobakah.jewelcase.mobile.ui.playlists

import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyLogin
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState

/** Phase 0: the login spike. Phase 2 moves the client ID and Connect to Settings → Spotify. */
@Composable
fun PlaylistsScreen(modifier: Modifier = Modifier, viewModel: PlaylistsViewModel = viewModel()) {
    val clientId by viewModel.clientId.collectAsStateWithLifecycle()
    val login by viewModel.login.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val connect = {
        viewModel.connect()?.let { CustomTabsIntent.Builder().build().launchUrl(context, it.toUri()) }
    }

    if (clientId == null) {
        ClientIdForm(onSave = viewModel::saveClientId, modifier = modifier)
        return
    }
    when (val state = login) {
        is SpotifyLogin.State.Connected -> Column(
            modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                stringResource(R.string.spotify_connected_as, state.displayName),
                style = MaterialTheme.typography.titleLargeEmphasized,
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(R.string.spotify_granted_scopes, state.scope),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            OutlinedButton(onClick = viewModel::disconnect) { Text(stringResource(R.string.spotify_disconnect)) }
            AppRemotePanel(viewModel, Modifier.weight(1f))
        }

        SpotifyLogin.State.Finishing -> Column(
            modifier = modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stringResource(R.string.spotify_finishing), style = MaterialTheme.typography.titleMedium)
            LinearWavyProgressIndicator()
        }

        else -> EmptyState(
            icon = painterResource(R.drawable.ic_queue_music),
            title = stringResource(R.string.spotify_connect_title),
            body = (state as? SpotifyLogin.State.Failed)?.let { stringResource(R.string.spotify_failed, it.reason) }
                ?: stringResource(R.string.spotify_connect_body),
            modifier = modifier,
            action = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(onClick = { connect() }) { Text(stringResource(R.string.spotify_connect)) }
                    TextButton(onClick = viewModel::forgetClientId) {
                        Text(stringResource(R.string.spotify_change_client_id))
                    }
                }
            }
        )
    }
}

@Composable
private fun ClientIdForm(onSave: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    val valid = text.trim().matches(Regex("[0-9a-fA-F]{32}"))
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            stringResource(R.string.spotify_client_id_title),
            style = MaterialTheme.typography.headlineSmallEmphasized
        )
        Text(
            stringResource(R.string.spotify_client_id_body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(R.string.spotify_client_id_label)) },
            singleLine = true,
            isError = text.isNotBlank() && !valid,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = { onSave(text) }, enabled = valid) { Text(stringResource(R.string.spotify_save)) }
    }
}
