package io.github.sobakah.jewelcase.mobile.ui.settings

import android.app.Application
import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.PlaylistSongSort
import io.github.sobakah.jewelcase.mobile.library.SpotifyKeep
import io.github.sobakah.jewelcase.mobile.playback.Crossfade
import io.github.sobakah.jewelcase.mobile.playback.ReplayGainMode
import io.github.sobakah.jewelcase.mobile.settings.AppIcon
import io.github.sobakah.jewelcase.mobile.settings.AppLanguage
import io.github.sobakah.jewelcase.mobile.settings.AppLanguages
import io.github.sobakah.jewelcase.mobile.settings.LyricsLayout
import io.github.sobakah.jewelcase.mobile.settings.PopularMode
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import io.github.sobakah.jewelcase.mobile.sync.DesktopSync
import io.github.sobakah.jewelcase.mobile.sync.SyncController
import io.github.sobakah.jewelcase.mobile.ui.playlists.LocalPlaylistSongSortChoices
import io.github.sobakah.jewelcase.mobile.ui.playlists.PlaylistSongSortChoices
import kotlin.math.roundToInt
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
    val lyricsLayout: StateFlow<LyricsLayout> =
        settings.lyricsLayout.stateIn(viewModelScope, SharingStarted.Eagerly, LyricsLayout.OriginalTop)
    val lyricsLrclib: StateFlow<Boolean> = settings.lyricsLrclib.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val lyricsRomanize: StateFlow<Boolean> =
        settings.lyricsRomanize.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val songs: StateFlow<Int> = library.dao.trackCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val account = container.spotifyAccount
    val clientId: StateFlow<String?> = settings.spotifyClientId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The login lacks a permission added since (the device Spotify plays on, the followed artists). */
    val needsReconnect: StateFlow<Boolean> = settings.spotifyScopes
        .map(SpotifyAuth::lacksAdded)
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

/** Settings (DESIGN.md §7.3), one list of sections. */
@Composable
fun SettingsScreen(onClose: () -> Unit, viewModel: SettingsViewModel = viewModel()) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val replayGain by viewModel.replayGain.collectAsStateWithLifecycle()
    val restoreQueue by viewModel.restoreQueue.collectAsStateWithLifecycle()
    val shuffleAlbums by viewModel.settings.shuffleAlbums.collectAsStateWithLifecycle(false)
    val listeningStats by viewModel.settings.listeningStats.collectAsStateWithLifecycle(true)
    val crossfade by viewModel.settings.crossfadeSeconds.collectAsStateWithLifecycle(0)
    val crossfadeAlbums by viewModel.settings.crossfadeAlbums.collectAsStateWithLifecycle(false)
    var choosingCrossfade by rememberSaveable { mutableStateOf(false) }
    var deletingStats by rememberSaveable { mutableStateOf(false) }
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val scan by viewModel.library.state.collectAsStateWithLifecycle()
    val account by viewModel.account.state.collectAsStateWithLifecycle()
    val clientId by viewModel.clientId.collectAsStateWithLifecycle()
    val needsReconnect by viewModel.needsReconnect.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var choosingGain by rememberSaveable { mutableStateOf(false) }
    var choosingLayout by rememberSaveable { mutableStateOf(false) }
    var choosingSpotifyKeep by rememberSaveable { mutableStateOf(false) }
    val spotifyKeep by viewModel.settings.spotifyKeep.collectAsStateWithLifecycle(SpotifyKeep.Month)
    var choosingPlaylistSort by rememberSaveable { mutableStateOf(false) }
    val playlistSort by viewModel.settings.playlistSongSortDefault.collectAsStateWithLifecycle(PlaylistSongSort.Custom)
    var choosingLocalSort by rememberSaveable { mutableStateOf(false) }
    val localSort by viewModel.settings.localPlaylistSongSortDefault.collectAsStateWithLifecycle(
        PlaylistSongSort.Custom
    )
    var showingLicences by rememberSaveable { mutableStateOf(false) }
    var choosingIcon by rememberSaveable { mutableStateOf(false) }
    val lyricsLayout by viewModel.lyricsLayout.collectAsStateWithLifecycle()
    val popular by viewModel.settings.popularSongs.collectAsStateWithLifecycle(PopularMode.Off)
    var choosingPopular by rememberSaveable { mutableStateOf(false) }
    val lyricsLrclib by viewModel.lyricsLrclib.collectAsStateWithLifecycle()
    val lyricsRomanize by viewModel.lyricsRomanize.collectAsStateWithLifecycle()
    var editingClientId by rememberSaveable { mutableStateOf(false) }
    // The desktop sync (docs/SYNC.md): its folder, and how the last sync went.
    val sync = (LocalContext.current.applicationContext as JewelcaseApplication).container.desktopSync
    val syncFolder by viewModel.settings.syncFolder.collectAsStateWithLifecycle(null)
    val syncReady by viewModel.settings.syncReady.collectAsStateWithLifecycle(false)
    val lastSync by viewModel.settings.lastSync.collectAsStateWithLifecycle(null)
    val syncState by sync.state.collectAsStateWithLifecycle()
    val syncDevices by sync.devices.collectAsStateWithLifecycle(emptyList())
    val nas by viewModel.settings.nas.collectAsStateWithLifecycle(null)
    val throughNas = nas != null && viewModel.settings.syncThroughNas.collectAsStateWithLifecycle(false).value
    val chooseSyncFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) sync.folderChosen(uri)
    }
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.library.folderChosen(uri)
    }
    val context = LocalContext.current
    val appIcons = (context.applicationContext as JewelcaseApplication).container.appIcons
    var appIcon by remember { mutableStateOf(appIcons.current()) }
    val languages = remember(context) { AppLanguages(context) }
    var choosingLanguage by rememberSaveable { mutableStateOf(false) }
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }

    // A Scaffold lays the list out below the bar: in a plain Column the scrolled rows were drawn
    // over the bar's lower edge, which also cut the Back button's touch area to 32 dp.
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                }
            )
        },
        modifier = Modifier.fillMaxSize()
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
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
            // Jewelcase's *Popular Songs* (Artist Pages); off by default here (the owner).
            ListItem(
                supportingContent = { Text(stringResource(popular.label())) },
                modifier = Modifier.clickable { choosingPopular = true }
            ) { Text(stringResource(R.string.settings_popular)) }

            // The pull from the NAS writes into the music folder (DESIGN.md §4.4).
            Section(R.string.settings_nas)
            NasSection(folderChosen = folder != null) {
                chooseFolder.launch(
                    DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents",
                        "primary:${Environment.DIRECTORY_MUSIC}"
                    )
                )
            }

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

            // The desktop's two defaults (Preferences → Playlists): the phone's own, Spotify's.
            Section(R.string.settings_playlists)
            Text(
                stringResource(R.string.settings_playlist_sort_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            ListItem(
                supportingContent = {
                    Text(stringResource(LocalPlaylistSongSortChoices.first { it.first == localSort }.second))
                },
                modifier = Modifier.clickable { choosingLocalSort = true }
            ) { Text(stringResource(R.string.settings_local_playlist_sort)) }
            ListItem(
                supportingContent = {
                    Text(
                        stringResource(
                            PlaylistSongSortChoices.first { it.first == playlistSort }.second
                        )
                    )
                },
                modifier = Modifier.clickable { choosingPlaylistSort = true }
            ) { Text(stringResource(R.string.settings_playlist_sort)) }

            Section(R.string.settings_playback)
            ListItem(
                supportingContent = { Text(stringResource(replayGain.label())) },
                modifier = Modifier.clickable { choosingGain = true }
            ) { Text(stringResource(R.string.settings_replay_gain)) }
            SwitchRow(R.string.settings_restore_queue, R.string.settings_restore_queue_body, restoreQueue) { on ->
                scope.launch { viewModel.settings.setRestoreQueue(on) }
            }
            SwitchRow(
                R.string.settings_shuffle_albums,
                R.string.settings_shuffle_albums_body,
                shuffleAlbums
            ) { on ->
                scope.launch { viewModel.settings.setShuffleAlbums(on) }
            }
            // Jewelcase's crossfade between library songs (off), and within albums (off: gapless).
            ListItem(
                supportingContent = {
                    Text(
                        if (crossfade == 0) {
                            stringResource(R.string.settings_crossfade_off)
                        } else {
                            pluralStringResource(R.plurals.settings_crossfade_seconds, crossfade, crossfade)
                        }
                    )
                },
                modifier = Modifier.clickable { choosingCrossfade = true }
            ) { Text(stringResource(R.string.settings_crossfade)) }
            if (crossfade > 0) {
                SwitchRow(
                    R.string.settings_crossfade_albums,
                    R.string.settings_crossfade_albums_body,
                    crossfadeAlbums
                ) { on ->
                    scope.launch { viewModel.settings.setCrossfadeAlbums(on) }
                }
            }
            // Jewelcase's: the log for the listening statistics (on), and deleting it.
            SwitchRow(R.string.settings_listening_stats, R.string.settings_listening_stats_body, listeningStats) { on ->
                scope.launch { viewModel.settings.setListeningStats(on) }
            }
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_delete_stats_body)) },
                modifier = Modifier.clickable { deletingStats = true }
            ) { Text(stringResource(R.string.settings_delete_stats)) }

            Section(R.string.settings_lyrics)
            ListItem(
                supportingContent = { Text(stringResource(lyricsLayout.label())) },
                modifier = Modifier.clickable { choosingLayout = true }
            ) { Text(stringResource(R.string.settings_lyrics_layout)) }
            SwitchRow(
                R.string.settings_lyrics_romanize,
                R.string.settings_lyrics_romanize_body,
                lyricsRomanize
            ) { on ->
                scope.launch { viewModel.settings.setLyricsRomanize(on) }
            }
            SwitchRow(R.string.settings_lyrics_lrclib, R.string.settings_lyrics_lrclib_body, lyricsLrclib) { on ->
                scope.launch { viewModel.settings.setLyricsLrclib(on) }
            }

            Section(R.string.settings_appearance)
            // The phone's settings have the same choice (Apps → Jewelcase → Language).
            ListItem(
                supportingContent = { Text(languages.current().title()) },
                modifier = Modifier.clickable { choosingLanguage = true }
            ) { Text(stringResource(R.string.settings_language)) }
            ListItem(
                leadingContent = { AppIconImage(appIcon, 40.dp) },
                supportingContent = { Text(stringResource(appIcon.title)) },
                modifier = Modifier.clickable { choosingIcon = true }
            ) { Text(stringResource(R.string.settings_app_icon)) }

            Section(R.string.settings_online)
            SwitchRow(
                R.string.settings_online_lookups,
                R.string.settings_online_body,
                online == true,
                viewModel::setOnline
            )
            // Jewelcase's *Keep Spotify's Data*: Spotify's terms allow keeping it only for a while.
            ListItem(
                supportingContent = {
                    Text(stringResource(R.string.settings_spotify_keep_body, stringResource(spotifyKeep.label())))
                },
                modifier = Modifier.clickable { choosingSpotifyKeep = true }
            ) { Text(stringResource(R.string.settings_spotify_keep)) }
            KeptSection((LocalContext.current.applicationContext as JewelcaseApplication).container.kept)

            Section(R.string.settings_sync)
            if (nas != null) {
                SwitchRow(
                    R.string.settings_sync_through_nas,
                    R.string.settings_sync_through_nas_body,
                    throughNas
                ) { on ->
                    scope.launch {
                        viewModel.settings.setSyncThroughNas(on)
                        sync.syncNow()
                    }
                }
            }
            if (!throughNas) {
                ListItem(
                    supportingContent = {
                        Text(
                            folderName(syncFolder, stringResource(R.string.settings_internal_storage))
                                ?: stringResource(R.string.settings_sync_no_folder)
                        )
                    },
                    modifier = Modifier.clickable { chooseSyncFolder.launch(null) }
                ) { Text(stringResource(R.string.settings_sync_folder)) }
            }
            if (syncReady) {
                ListItem(
                    supportingContent = { Text(syncStatus(syncState, lastSync)) },
                    modifier = Modifier.clickable(enabled = syncState !is SyncController.State.Syncing) {
                        sync.syncNow()
                    }
                ) { Text(stringResource(R.string.settings_sync_now)) }
                if (syncDevices.isNotEmpty()) {
                    ListItem(supportingContent = { Text(stringResource(R.string.settings_sync_devices_body)) }) {
                        Text(stringResource(R.string.settings_sync_devices))
                    }
                    syncDevices.forEach { device ->
                        DeviceRow(device, named = syncDevices.count { it.name == device.name } > 1) { on ->
                            sync.setSynced(device.id, on)
                        }
                    }
                }
            }

            Section(R.string.settings_about)
            ListItem(supportingContent = { Text(version) }) { Text(stringResource(R.string.settings_version)) }
            UpdateSection()
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_licences_body)) },
                modifier = Modifier.clickable { showingLicences = true }
            ) { Text(stringResource(R.string.settings_licences)) }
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
        ChoiceDialog(
            R.string.settings_replay_gain,
            ReplayGainMode.entries,
            replayGain,
            label = { stringResource(it.label()) },
            description = { it.description() },
            onChoose = { mode ->
                scope.launch { viewModel.settings.setReplayGain(mode) }
                choosingGain = false
            },
            onDismiss = { choosingGain = false }
        )
    }

    if (choosingCrossfade) {
        var seconds by rememberSaveable { mutableFloatStateOf(crossfade.toFloat()) }
        AlertDialog(
            onDismissRequest = { choosingCrossfade = false },
            title = { Text(stringResource(R.string.settings_crossfade)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        if (seconds.roundToInt() == 0) {
                            stringResource(R.string.settings_crossfade_off)
                        } else {
                            pluralStringResource(
                                R.plurals.settings_crossfade_seconds,
                                seconds.roundToInt(),
                                seconds.roundToInt()
                            )
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = seconds,
                        onValueChange = { seconds = it },
                        valueRange = 0f..Crossfade.MAX_SECONDS.toFloat(),
                        steps = Crossfade.MAX_SECONDS - 1
                    )
                    Text(
                        stringResource(R.string.settings_crossfade_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    choosingCrossfade = false
                    scope.launch { viewModel.settings.setCrossfadeSeconds(seconds.roundToInt()) }
                }) { Text(stringResource(R.string.settings_crossfade_done)) }
            },
            dismissButton = {
                TextButton(onClick = { choosingCrossfade = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (deletingStats) {
        val stats = (LocalContext.current.applicationContext as JewelcaseApplication).container.statsDao
        AlertDialog(
            onDismissRequest = { deletingStats = false },
            title = { Text(stringResource(R.string.settings_delete_stats_title)) },
            text = { Text(stringResource(R.string.settings_delete_stats_question)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingStats = false
                    scope.launch { stats.deleteAll() }
                }) { Text(stringResource(R.string.settings_delete_stats_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { deletingStats = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showingLicences) {
        AlertDialog(
            onDismissRequest = { showingLicences = false },
            title = { Text(stringResource(R.string.settings_licences)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    stringArrayResource(R.array.licences).forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showingLicences = false }) { Text(stringResource(R.string.settings_close)) }
            }
        )
    }

    if (choosingLanguage) {
        ChoiceDialog(
            R.string.settings_language,
            AppLanguage.entries,
            languages.current(),
            label = { it.title() },
            onChoose = { language ->
                choosingLanguage = false
                languages.choose(language)
            },
            onDismiss = { choosingLanguage = false }
        )
    }

    if (choosingIcon) {
        AppIconDialog(
            appIcon,
            onChoose = { icon ->
                appIcons.choose(icon)
                appIcon = icon
                choosingIcon = false
            },
            onDismiss = { choosingIcon = false }
        )
    }

    if (choosingLocalSort) {
        ChoiceDialog(
            R.string.settings_local_playlist_sort,
            LocalPlaylistSongSortChoices.map { it.first },
            localSort,
            label = { sort -> stringResource(LocalPlaylistSongSortChoices.first { it.first == sort }.second) },
            description = null,
            onChoose = { sort ->
                scope.launch { viewModel.settings.setLocalPlaylistSongSortDefault(sort) }
                choosingLocalSort = false
            },
            onDismiss = { choosingLocalSort = false }
        )
    }
    if (choosingPlaylistSort) {
        ChoiceDialog(
            R.string.settings_playlist_sort,
            PlaylistSongSortChoices.map { it.first },
            playlistSort,
            label = { sort -> stringResource(PlaylistSongSortChoices.first { it.first == sort }.second) },
            description = null,
            onChoose = { sort ->
                scope.launch { viewModel.settings.setPlaylistSongSortDefault(sort) }
                choosingPlaylistSort = false
            },
            onDismiss = { choosingPlaylistSort = false }
        )
    }
    if (choosingSpotifyKeep) {
        ChoiceDialog(
            R.string.settings_spotify_keep,
            SpotifyKeep.entries,
            spotifyKeep,
            label = { stringResource(it.label()) },
            onChoose = { keep ->
                scope.launch { viewModel.settings.setSpotifyKeep(keep) }
                choosingSpotifyKeep = false
            },
            onDismiss = { choosingSpotifyKeep = false }
        )
    }
    if (choosingPopular) {
        ChoiceDialog(
            R.string.settings_popular,
            PopularMode.entries,
            popular,
            label = { stringResource(it.label()) },
            description = { it.description() },
            onChoose = { mode ->
                scope.launch { viewModel.settings.setPopularSongs(mode) }
                choosingPopular = false
            },
            onDismiss = { choosingPopular = false }
        )
    }
    if (choosingLayout) {
        ChoiceDialog(
            R.string.settings_lyrics_layout,
            LyricsLayout.entries,
            lyricsLayout,
            label = { stringResource(it.label()) },
            onChoose = { layout ->
                scope.launch { viewModel.settings.setLyricsLayout(layout) }
                choosingLayout = false
            },
            onDismiss = { choosingLayout = false }
        )
    }
}

/** A setting's choices as radio buttons, one line each (with a description if given). */
@Composable
internal fun <T> ChoiceDialog(
    title: Int,
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    description: ((T) -> Int)? = null,
    onChoose: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                choices.forEach { choice ->
                    ListItem(
                        leadingContent = { RadioButton(selected = choice == selected, onClick = null) },
                        // On the dialog's own surface, not a box of their own.
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        supportingContent = description?.let { d -> { Text(stringResource(d(choice))) } },
                        modifier = Modifier.fillMaxWidth().selectable(
                            selected = choice == selected,
                            role = Role.RadioButton,
                            onClick = { onChoose(choice) }
                        )
                    ) { Text(label(choice)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_close)) }
        }
    )
}

@Composable
private fun AppLanguage.title(): String = label ?: stringResource(R.string.settings_language_system)

private fun SpotifyKeep.label() = when (this) {
    SpotifyKeep.Week -> R.string.spotify_keep_week
    SpotifyKeep.Month -> R.string.spotify_keep_month
    SpotifyKeep.ThreeMonths -> R.string.spotify_keep_three_months
    SpotifyKeep.ForGood -> R.string.spotify_keep_for_good
}

private fun PopularMode.label() = when (this) {
    PopularMode.Off -> R.string.settings_popular_off
    PopularMode.Played -> R.string.settings_popular_played
    PopularMode.WithDeezer -> R.string.settings_popular_deezer
}

private fun PopularMode.description() = when (this) {
    PopularMode.Off -> R.string.settings_popular_off_body
    PopularMode.Played -> R.string.settings_popular_played_body
    PopularMode.WithDeezer -> R.string.settings_popular_deezer_body
}

private fun LyricsLayout.label() = when (this) {
    LyricsLayout.OriginalTop -> R.string.lyrics_layout_original_top
    LyricsLayout.RomanizationTop -> R.string.lyrics_layout_romanization_top
    LyricsLayout.OriginalOnly -> R.string.lyrics_layout_original_only
}

@Composable
private fun Section(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() }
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

/**
 * Settings → App Icon: Jewelcase's discs as the launcher shows them (masked to its shape), the
 * chosen one marked, scrolling when they don't fit. Choosing changes the launcher's entry once
 * the app is left.
 */
@Composable
private fun AppIconDialog(current: AppIcon, onChoose: (AppIcon) -> Unit, onDismiss: () -> Unit) {
    val chosenFill = MaterialTheme.colorScheme.secondaryContainer
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_app_icon)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.settings_app_icon_body), style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon.entries.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { icon ->
                                val chosen = icon == current
                                val fill = if (chosen) chosenFill else Color.Transparent
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .selectable(chosen, role = Role.RadioButton) { onChoose(icon) }
                                        .background(fill)
                                        .padding(vertical = 8.dp)
                                ) {
                                    AppIconImage(icon, 56.dp)
                                    Text(
                                        stringResource(icon.title),
                                        style = MaterialTheme.typography.labelMedium,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_close)) }
        }
    )
}

/** A disc's launcher icon, drawn by Android (its adaptive icon, in the launcher's shape). */
@Composable
private fun AppIconImage(icon: AppIcon, size: Dp) {
    val resources = LocalResources.current
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val image = remember(icon, pixels, resources) {
        ResourcesCompat.getDrawable(resources, icon.mipmap, null)
            ?.toBitmap(pixels, pixels)
            ?.asImageBitmap()
    }
    image?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
}

/**
 * A setting that is on or off: the whole row is the switch (TalkBack reads its title, text and
 * state as one; a tap anywhere on it toggles).
 */
@Composable
internal fun SwitchRow(title: Int, body: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        supportingContent = { Text(stringResource(body)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
    ) { Text(stringResource(title)) }
}

/**
 * Another device in the sync folder, on or off (as [SwitchRow]): its name and when it last
 * wrote; [named] (another device has the same name): the start of its ID too.
 */
@Composable
private fun DeviceRow(device: DesktopSync.Device, named: Boolean, onChange: (Boolean) -> Unit) {
    val written = android.text.format.DateUtils
        .getRelativeTimeSpanString(device.written, System.currentTimeMillis(), 60_000L)
        .toString()
    ListItem(
        supportingContent = {
            Text(
                if (named) {
                    stringResource(R.string.settings_sync_device_written_id, written, device.id.take(8))
                } else {
                    stringResource(R.string.settings_sync_device_written, written)
                }
            )
        },
        trailingContent = { Switch(checked = device.synced, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = device.synced, role = Role.Switch, onValueChange = onChange)
    ) { Text(device.name) }
}

/** How the last sync went, as Settings → Sync says it. */
@Composable
private fun syncStatus(state: SyncController.State, lastSync: Long?): String {
    val last = lastSync?.let {
        android.text.format.DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), 60_000L).toString()
    }
    return when (state) {
        SyncController.State.Syncing -> stringResource(R.string.settings_sync_syncing)

        is SyncController.State.Failed -> stringResource(R.string.settings_sync_failed, state.reason)

        is SyncController.State.Done -> when {
            state.devices.isEmpty() -> stringResource(R.string.settings_sync_alone)
            state.synced.isEmpty() -> stringResource(R.string.settings_sync_all_off)
            else -> stringResource(R.string.settings_sync_done, state.synced.joinToString(", "))
        } +
            if (state.skipped.isEmpty()) {
                ""
            } else {
                " " +
                    pluralStringResource(R.plurals.settings_sync_skipped, state.skipped.size, state.skipped.size)
            }

        SyncController.State.Idle -> last?.let { stringResource(R.string.settings_sync_last, it) }
            ?: stringResource(R.string.settings_sync_never)
    }
}
