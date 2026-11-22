package io.github.sobakah.jewelcase.mobile.ui.settings

import android.app.Application
import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.playback.ReplayGainMode
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    val settings = container.settings
    val library = container.library
    val folder: StateFlow<String?> = settings.musicFolder.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val replayGain: StateFlow<ReplayGainMode> =
        settings.replayGain.stateIn(viewModelScope, SharingStarted.Eagerly, ReplayGainMode.Auto)
    val restoreQueue: StateFlow<Boolean> = settings.restoreQueue.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val songs: StateFlow<Int> = library.dao.trackCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val account = container.spotifyAccount
    val clientId: StateFlow<String?> = settings.spotifyClientId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The login lacks a permission added since (which device Spotify plays on). */
    val needsReconnect: StateFlow<Boolean> = settings.spotifyScopes
        .map { SpotifyAuth.PLAYBACK_STATE !in it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val online: StateFlow<Boolean?> = settings.onlineLookups.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setOnline(on: Boolean) {
        viewModelScope.launch {
            settings.setOnlineLookups(on)
            if (on) container.playlists.onlineTurnedOn()
        }
    }

    fun setClientId(id: String?) {
        viewModelScope.launch {
            if (id != clientId.value) account.disconnect()
            settings.setSpotifyClientId(id)
        }
    }
}

/** "Music" for the tree of the phone's Music folder: the folder's path after the volume. */
private fun folderName(treeUri: String?, internal: String): String? {
    treeUri ?: return null
    val id = runCatching { DocumentsContract.getTreeDocumentId(treeUri.toUri()) }.getOrNull() ?: return null
    return id.substringAfter(':').ifEmpty { internal }
}

/** Settings (DESIGN.md §7.3): Library, Spotify, Playback, Online, About. Lyrics come with phase 4. */
@Composable
fun SettingsScreen(onClose: () -> Unit, viewModel: SettingsViewModel = viewModel()) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val replayGain by viewModel.replayGain.collectAsStateWithLifecycle()
    val restoreQueue by viewModel.restoreQueue.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val scan by viewModel.library.state.collectAsStateWithLifecycle()
    val account by viewModel.account.state.collectAsStateWithLifecycle()
    val clientId by viewModel.clientId.collectAsStateWithLifecycle()
    val needsReconnect by viewModel.needsReconnect.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var choosingGain by rememberSaveable { mutableStateOf(false) }
    var editingClientId by rememberSaveable { mutableStateOf(false) }
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.library.folderChosen(uri)
    }
    val context = LocalContext.current
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }

    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                }
            )
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Section(R.string.settings_library)
                ListItem(
                    supportingContent = {
                        Text(
                            folderName(folder, stringResource(R.string.settings_internal_storage))
                                ?: stringResource(R.string.settings_no_folder)
                        )
                    },
                    modifier = Modifier.clickable {
                        chooseFolder.launch(
                            DocumentsContract.buildDocumentUri(
                                "com.android.externalstorage.documents",
                                "primary:${Environment.DIRECTORY_MUSIC}"
                            )
                        )
                    }
                ) { Text(stringResource(R.string.settings_music_folder)) }
                ListItem(
                    supportingContent = {
                        Text(
                            if (scan is Library.State.Scanning) {
                                stringResource(R.string.settings_scanning)
                            } else {
                                pluralStringResource(R.plurals.library_songs, songs, songs)
                            }
                        )
                    },
                    modifier = Modifier.clickable(enabled = folder != null) { viewModel.library.rescan() }
                ) { Text(stringResource(R.string.library_rescan)) }

                Section(R.string.settings_spotify)
                SpotifySettings(
                    account = account,
                    clientId = clientId,
                    needsReconnect = needsReconnect,
                    onEditClientId = { editingClientId = true },
                    onConnect = {
                        clientId?.let { id ->
                            CustomTabsIntent.Builder().build().launchUrl(context, viewModel.account.begin(id).toUri())
                        }
                    },
                    onDisconnect = viewModel.account::disconnect
                )

                Section(R.string.settings_playback)
                ListItem(
                    supportingContent = { Text(stringResource(replayGain.label())) },
                    modifier = Modifier.clickable { choosingGain = true }
                ) { Text(stringResource(R.string.settings_replay_gain)) }
                ListItem(
                    supportingContent = { Text(stringResource(R.string.settings_restore_queue_body)) },
                    trailingContent = {
                        Switch(
                            checked = restoreQueue,
                            onCheckedChange = { on -> scope.launch { viewModel.settings.setRestoreQueue(on) } }
                        )
                    },
                    modifier = Modifier.clickable { scope.launch { viewModel.settings.setRestoreQueue(!restoreQueue) } }
                ) { Text(stringResource(R.string.settings_restore_queue)) }

                Section(R.string.settings_online)
                ListItem(
                    supportingContent = { Text(stringResource(R.string.settings_online_body)) },
                    trailingContent = { Switch(checked = online == true, onCheckedChange = viewModel::setOnline) },
                    modifier = Modifier.clickable { viewModel.setOnline(online != true) }
                ) { Text(stringResource(R.string.settings_online_lookups)) }

                Section(R.string.settings_about)
                ListItem(supportingContent = { Text(version) }) { Text(stringResource(R.string.settings_version)) }
            }
        }
    }

    if (editingClientId) {
        ClientIdDialog(
            current = clientId,
            onSave = {
                viewModel.setClientId(it)
                editingClientId = false
            },
            onDismiss = { editingClientId = false }
        )
    }

    if (choosingGain) {
        AlertDialog(
            onDismissRequest = { choosingGain = false },
            title = { Text(stringResource(R.string.settings_replay_gain)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    ReplayGainMode.entries.forEach { mode ->
                        ListItem(
                            leadingContent = { RadioButton(selected = mode == replayGain, onClick = null) },
                            // On the dialog's own surface, not a box of their own.
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            supportingContent = { Text(stringResource(mode.description())) },
                            modifier = Modifier.fillMaxWidth().selectable(
                                selected = mode == replayGain,
                                role = Role.RadioButton,
                                onClick = {
                                    scope.launch { viewModel.settings.setReplayGain(mode) }
                                    choosingGain = false
                                }
                            )
                        ) { Text(stringResource(mode.label())) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingGain = false }) { Text(stringResource(R.string.settings_close)) }
            }
        )
    }
}

@Composable
private fun Section(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
    )
}

private fun ReplayGainMode.label() = when (this) {
    ReplayGainMode.Off -> R.string.replay_gain_off
    ReplayGainMode.Auto -> R.string.replay_gain_auto
    ReplayGainMode.Track -> R.string.replay_gain_track
    ReplayGainMode.Album -> R.string.replay_gain_album
}

private fun ReplayGainMode.description() = when (this) {
    ReplayGainMode.Off -> R.string.replay_gain_off_body
    ReplayGainMode.Auto -> R.string.replay_gain_auto_body
    ReplayGainMode.Track -> R.string.replay_gain_track_body
    ReplayGainMode.Album -> R.string.replay_gain_album_body
}
