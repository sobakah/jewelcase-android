package io.github.sobakah.jewelcase.mobile.ui.playlists

import android.app.Application
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.core.sortKey
import io.github.sobakah.jewelcase.mobile.library.PlaylistsSort
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.matchesWords
import io.github.sobakah.jewelcase.mobile.library.sortedByKey
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyPlaylists
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.components.SortMenu
import io.github.sobakah.jewelcase.mobile.ui.components.TabMenuItem
import io.github.sobakah.jewelcase.mobile.ui.components.TabTopBar
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.spotify.ShelfHeader
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PlaylistsViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    val account: StateFlow<SpotifyAccount.State> = container.spotifyAccount.state
    val sync: StateFlow<SpotifyPlaylists.State> = container.playlists.state
    val sort: StateFlow<PlaylistsSort> =
        container.settings.playlistsSort.stateIn(viewModelScope, SharingStarted.Eagerly, PlaylistsSort.Spotify)

    private val playlistRows =
        container.spotifyDao.playlistRows().shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    /** Liked Songs and the account's own (and collaborative) playlists, in the chosen order. */
    val rows: StateFlow<List<PlaylistRow>> = combine(
        playlistRows,
        container.settings.playlistsSort,
        container.localPlaylists.dao.linkedIds()
    ) {
            rows,
            sort,
            linked
        ->
        // A playlist linked with a local one shows as that one (DESIGN.md §5.5).
        rows.filter { it.playlist.owned && it.playlist.id !in linked }.sortedFor(sort)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Others' playlists (Spotify shares only their names in Development Mode), folded at the end. */
    val followed: StateFlow<List<PlaylistRow>> = combine(
        playlistRows,
        container.settings.playlistsSort
    ) {
            rows,
            sort
        ->
        rows.filter { !it.playlist.owned }.sortedFor(sort)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val showFollowed: StateFlow<Boolean> =
        container.settings.showFollowedPlaylists.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setSort(sort: PlaylistsSort) {
        viewModelScope.launch { container.settings.setPlaylistsSort(sort) }
    }

    fun toggleFollowed() {
        viewModelScope.launch { container.settings.setShowFollowedPlaylists(!showFollowed.value) }
    }

    /** Liked Songs first, then Spotify's order or by name. */
    private fun List<PlaylistRow>.sortedFor(sort: PlaylistsSort) = when (sort) {
        PlaylistsSort.Spotify -> sortedBy { it.playlist.position }

        PlaylistsSort.Name -> sortedByKey(compareBy<Pair<Boolean, String>>({ it.first }, { it.second })) {
            (it.playlist.id != SpotifyPlaylistEntity.LIKED_SONGS) to sortKey(it.playlist.name)
        }
    }

    /** `null`: not asked yet. Starts as `false` so the question doesn't flash while loading. */
    val online: StateFlow<Boolean?> =
        container.settings.onlineLookups.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun refresh() = container.playlists.refresh()

    fun answerOnline(on: Boolean) {
        viewModelScope.launch {
            container.settings.setOnlineLookups(on)
            if (on) container.playlists.onlineTurnedOn()
        }
    }
}

/**
 * The Playlists tab (DESIGN.md §7.2): Liked Songs, then the playlists in Spotify's order; pull
 * to read Spotify again. `LoadingIndicator` is still `ExperimentalMaterial3ExpressiveApi` in
 * Material3 1.5 (`PullToRefreshBox` is stable).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaylistsScreen(open: (PageKey) -> Unit, openSettings: () -> Unit, viewModel: PlaylistsViewModel = viewModel()) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val followed by viewModel.followed.collectAsStateWithLifecycle()
    val showFollowed by viewModel.showFollowed.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    // The phone's own playlists come first, also without Spotify.
    val local: LocalPlaylistsViewModel = viewModel()
    val localRows by local.rows.collectAsStateWithLifecycle()
    val covers by local.covers.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val notImported = stringResource(R.string.local_playlist_import_failed)
    val resources = LocalResources.current
    val importedText = { matched: Int, total: Int ->
        resources.getQuantityString(R.plurals.local_playlist_imported, total, matched, total)
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) {
            local.import(file) { result ->
                if (result == null) {
                    Toast.makeText(context, notImported, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, importedText(result.second, result.third), Toast.LENGTH_LONG).show()
                    open(PageKey.LocalPlaylistPage(result.first))
                }
            }
        }
    }
    // Any type: phones label playlist files differently (audio/x-mpegurl, application/octet-stream…).
    val importFile = { pickFile.launch(arrayOf("*/*")) }
    if (naming) {
        PlaylistNameDialog(
            R.string.local_playlist_new_title,
            stringResource(R.string.local_playlist_default_name),
            R.string.local_playlist_create,
            { naming = false }
        ) { name ->
            naming = false
            local.create(name) { open(PageKey.LocalPlaylistPage(it)) }
        }
    }

    // The tab's own search (null: closed), by name, as the Library's.
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val q = query.orEmpty()
    val searching = q.isNotBlank()
    val likedName = stringResource(R.string.liked_songs)
    val named = { row: PlaylistRow ->
        matchesWords(
            q,
            listOf(
                if (row.playlist.id ==
                    SpotifyPlaylistEntity.LIKED_SONGS
                ) {
                    likedName
                } else {
                    row.playlist.name
                }
            )
        )
    }
    val shownLocal = localRows.filter { matchesWords(q, listOf(it.name)) }
    val shownRows = rows.filter(named)
    val shownFollowed = followed.filter(named)
    val connected = account is SpotifyAccount.State.Connected

    Column(Modifier.fillMaxSize()) {
        TabTopBar(
            title = stringResource(R.string.nav_playlists),
            query = query,
            onQuery = { query = it },
            searchHint = stringResource(R.string.playlists_search),
            menu = listOfNotNull(
                TabMenuItem(R.string.local_playlist_new) { naming = true },
                TabMenuItem(R.string.local_playlist_import, importFile),
                TabMenuItem(R.string.playlists_refresh, viewModel::refresh).takeIf { connected }
            ),
            onStatistics = { open(PageKey.StatisticsPage) },
            onSettings = openSettings
        ) {
            if (connected) {
                SortMenu(
                    listOf(
                        PlaylistsSort.Spotify to R.string.sort_spotify,
                        PlaylistsSort.Name to R.string.sort_name
                    ),
                    sort,
                    viewModel::setSort
                )
            }
        }
        when (val state = account) {
            SpotifyAccount.State.Starting -> Unit

            is SpotifyAccount.State.Connected -> PullToRefreshBox(
                isRefreshing = sync is SpotifyPlaylists.State.Syncing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (online == null) item { OnlineQuestion(viewModel::answerOnline) }
                    (sync as? SpotifyPlaylists.State.Failed)?.let { item { SyncProblem(it.problem) } }
                    localPlaylists(
                        shownLocal,
                        covers,
                        onNew = { naming = true },
                        onImport = importFile,
                        open = open,
                        showActions = !searching
                    )
                    if (searching && shownLocal.isEmpty() && shownRows.isEmpty() && shownFollowed.isEmpty()) {
                        item(key = "no-matches") {
                            Text(
                                stringResource(R.string.playlists_no_matches),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                    if (!searching || shownRows.isNotEmpty()) {
                        item(key = "spotify-header") {
                            Text(
                                stringResource(R.string.playlists_from_spotify),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                                    .semantics { heading() }
                            )
                        }
                    }
                    items(shownRows, key = { it.playlist.id }) { row ->
                        PlaylistListRow(row) { open(PageKey.PlaylistPage(row.playlist.id)) }
                    }
                    if (shownFollowed.isNotEmpty()) {
                        item(key = "followed-header") {
                            // Open while searching, so a match is seen, and the header says so
                            // (folding it then would change the setting unseen).
                            ShelfHeader(
                                stringResource(R.string.playlists_followed, shownFollowed.size),
                                showFollowed || searching,
                                if (searching) ({}) else viewModel::toggleFollowed,
                                Modifier.padding(horizontal = 12.dp)
                            )
                        }
                        if (showFollowed || searching) {
                            items(shownFollowed, key = { it.playlist.id }) { row ->
                                PlaylistListRow(row) { open(PageKey.PlaylistPage(row.playlist.id)) }
                            }
                        }
                    }
                    if (!searching && rows.isEmpty() && followed.isEmpty() && sync !is SpotifyPlaylists.State.Syncing) {
                        item {
                            Text(
                                stringResource(R.string.playlists_none),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
                if (rows.isEmpty() && sync is SpotifyPlaylists.State.Syncing) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { DelayedLoadingIndicator() }
                }
            }

            else -> LazyColumn(Modifier.fillMaxSize()) {
                localPlaylists(
                    shownLocal,
                    covers,
                    onNew = { naming = true },
                    onImport = importFile,
                    open = open,
                    showActions = !searching
                )
                if (searching && shownLocal.isEmpty()) {
                    item(key = "no-matches") {
                        Text(
                            stringResource(R.string.playlists_no_matches),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                if (!searching) {
                    item(key = "connect") {
                        EmptyState(
                            icon = painterResource(R.drawable.ic_queue_music),
                            title = stringResource(R.string.spotify_connect_title),
                            body = stringResource(
                                if (state == SpotifyAccount.State.LoggedOut) {
                                    R.string.spotify_logged_out
                                } else {
                                    R.string.playlists_connect_body
                                }
                            ),
                            action = {
                                Button(onClick = openSettings) { Text(stringResource(R.string.playlists_set_up)) }
                            },
                            modifier = Modifier.fillParentMaxHeight(CONNECT_HEIGHT)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistListRow(row: PlaylistRow, onClick: () -> Unit) {
    val liked = row.playlist.id == SpotifyPlaylistEntity.LIKED_SONGS
    ListItem(
        leadingContent = {
            Cover(
                null,
                RoundedCornerShape(8.dp),
                Modifier.size(56.dp),
                imageUrl = row.playlist.imageUrl,
                placeholder = if (liked) R.drawable.ic_favorite else R.drawable.ic_queue_music
            )
        },
        supportingContent = { Text(playlistSummary(row), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(playlistName(row.playlist), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun playlistName(playlist: SpotifyPlaylistEntity) =
    if (playlist.id == SpotifyPlaylistEntity.LIKED_SONGS) stringResource(R.string.liked_songs) else playlist.name

/** "38 of 50 from your library", or why there's nothing to count. */
@Composable
private fun playlistSummary(row: PlaylistRow) = when {
    row.playlist.itemsHidden -> stringResource(R.string.playlist_hidden_short)
    row.playlist.readSnapshotId == null -> stringResource(R.string.playlist_not_read)
    row.songCount == 0 -> stringResource(R.string.playlist_empty)
    else -> stringResource(R.string.playlist_from_library_short, row.librarySongs, row.songCount)
}

/** Asked once (DESIGN.md §7.3: *Online* is off until the user answered). */
@Composable
private fun OnlineQuestion(answer: (Boolean) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.online_question_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.online_question_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.online_not_now)) }
                FilledTonalButton(onClick = { answer(true) }) { Text(stringResource(R.string.online_turn_on)) }
            }
        }
    }
}

@Composable
private fun SyncProblem(problem: SpotifyPlaylists.Problem) {
    val context = LocalContext.current
    val text = when (problem) {
        SpotifyPlaylists.Problem.Offline -> stringResource(R.string.sync_offline)

        is SpotifyPlaylists.Problem.RateLimited ->
            stringResource(R.string.sync_rate_limited, DateFormat.getTimeFormat(context).format(Date(problem.until)))

        is SpotifyPlaylists.Problem.Other -> stringResource(R.string.sync_failed, problem.reason)
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/** The share of the tab the "connect Spotify" note takes below the phone's playlists. */
private const val CONNECT_HEIGHT = 0.7f
