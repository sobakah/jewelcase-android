package io.github.sobakah.jewelcase.mobile.ui.playlists

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.PlaylistSongSort
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.matchesPlaylistSearch
import io.github.sobakah.jewelcase.mobile.library.sortedPlaylistSongs
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.components.ItemMenu
import io.github.sobakah.jewelcase.mobile.ui.components.SortMenu
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.rememberCopy
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A playlist song and where it plays from. */
data class PlaylistSong(val row: PlaylistItemRow, val source: Source) {
    /** As the queue takes it: the library file, or the Spotify song (also while *Likely*); unavailable: nothing. */
    val queueSong: QueueSong?
        get() = when (source) {
            is Source.Library -> QueueSong.Library(source.trackId)

            is Source.Likely, is Source.Spotify ->
                QueueSong.Stream(row.uri, row.title, row.artists, row.album, row.durationMs, row.imageUrl)

            is Source.Unavailable -> null
        }
}

/**
 * A Spotify playlist's songs as a local copy takes them: Spotify songs as themselves, Spotify's
 * "local files" as the library file they match, else left out.
 */
fun duplicateSongs(songs: List<PlaylistSong>): List<QueueSong> = songs.mapNotNull { song ->
    if (song.row.isLocal) {
        (song.source as? Source.Library)?.let { QueueSong.Library(it.trackId) }
    } else {
        with(song.row) { QueueSong.Stream(uri, title, artists, album, durationMs, imageUrl) }
    }
}

class PlaylistViewModel(application: Application, private val playlistId: String) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    val playlists = container.playlists
    val playlist: StateFlow<SpotifyPlaylistEntity?> =
        container.spotifyDao.playlist(playlistId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val songs: StateFlow<List<PlaylistSong>> = container.spotifyDao.items(playlistId)
        .map { rows -> rows.map { PlaylistSong(it, Source.of(it)) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val libraryOnly: StateFlow<Boolean> = container.settings.libraryOnlyPlaylists.map { playlistId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val sort: StateFlow<PlaylistSongSort> =
        container.settings.playlistSongSorts.map { it[playlistId] ?: PlaylistSongSort.Custom }
            .stateIn(viewModelScope, SharingStarted.Eagerly, PlaylistSongSort.Custom)

    fun setSort(sort: PlaylistSongSort) {
        viewModelScope.launch { container.settings.setPlaylistSongSort(playlistId, sort) }
    }

    fun setLibraryOnly(on: Boolean) {
        viewModelScope.launch { container.settings.setLibraryOnly(playlistId, on) }
    }

    /**
     * A local playlist with this one's name and songs in Spotify's order ([done] gets it):
     * Spotify songs as themselves (they play from a file as in any playlist), Spotify's "local
     * files" as the library file they match, else left out.
     */
    fun duplicate(done: (Long) -> Unit) {
        val name = playlist.value?.name ?: return
        val songs = duplicateSongs(this.songs.value)
        viewModelScope.launch { done(container.localPlaylists.create(name, songs)) }
    }
}

/**
 * A playlist (DESIGN.md §7.3): header with how many songs play from the library, Play and
 * Shuffle, *Only Songs in My Library*, the *Likely* banner, then the songs with their source.
 * Play, Shuffle and a tap queue the songs shown: library songs from the files, the rest from
 * Spotify (DESIGN.md §6.1).
 */
@Composable
fun PlaylistScreen(playlistId: String, open: (PageKey) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel(key = playlistId) { PlaylistViewModel(app, playlistId) }
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val libraryOnly by viewModel.libraryOnly.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    // The search in the bar: open, and what it looks for (Jewelcase's playlist search).
    var searching by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    val p = playlist ?: return
    val player = LocalPlayer.current
    val context = LocalContext.current
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var choosingFor by rememberSaveable { mutableStateOf<String?>(null) }

    val fromLibrary = songs.filter { it.source.playsFromLibrary }
    val likely = songs.filter { it.source is Source.Likely }
    val byRow = songs.associateBy { it.row.position }
    val shown = sortedPlaylistSongs((if (libraryOnly) fromLibrary else songs).map { it.row }, sort)
        .filter { searching.not() || matchesPlaylistSearch(it, search) }
        .mapNotNull { byRow[it.position] }
    val playable = shown.mapNotNull { it.queueSong }
    val origin = "playlist:${p.id}"

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                if (searching) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    TextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text(stringResource(R.string.playlist_search_hint)) },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = back) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                }
            },
            actions = {
                if (searching) {
                    IconButton(onClick = {
                        searching = false
                        search = ""
                    }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.playlist_search_close))
                    }
                } else {
                    IconButton(onClick = { searching = true }) {
                        Icon(painterResource(R.drawable.ic_search), stringResource(R.string.playlist_search))
                    }
                }
                SortMenu(
                    listOf(
                        PlaylistSongSort.Custom to R.string.sort_spotify,
                        PlaylistSongSort.Title to R.string.sort_title,
                        PlaylistSongSort.Artist to R.string.sort_artist,
                        PlaylistSongSort.Album to R.string.sort_album,
                        PlaylistSongSort.Added to R.string.sort_added_oldest,
                        PlaylistSongSort.AddedReversed to R.string.sort_added_newest,
                        PlaylistSongSort.Duration to R.string.sort_length
                    ),
                    sort,
                    viewModel::setSort
                )
                val copy = rememberCopy()
                ItemMenu(
                    onPlayNext = { player.playNextSongs(playable, origin) }.takeIf { playable.isNotEmpty() },
                    onAddToQueue = { player.addSongsToQueue(playable, origin) }.takeIf { playable.isNotEmpty() },
                    onOpenInSpotify = { SpotifyUris.open(context, "spotify:playlist:${p.id}") }
                        .takeIf { p.id != SpotifyPlaylistEntity.LIKED_SONGS },
                    onCopyTitle = { copy(p.name) },
                    onDuplicate = {
                        viewModel.duplicate { open(PageKey.LocalPlaylistPage(it)) }
                    }.takeIf { songs.isNotEmpty() }
                )
            }
        )
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Header(
                    p,
                    songs = songs.size,
                    library = fromLibrary.size,
                    playable = playable.size,
                    onPlay = { player.playSongs(playable, origin = origin) },
                    onShuffle = { player.playSongs(playable, origin = origin, shuffle = true) },
                    libraryOnly = libraryOnly.takeIf { fromLibrary.size < songs.size || it },
                    onLibraryOnly = viewModel::setLibraryOnly
                )
            }
            if (likely.isNotEmpty() && !libraryOnly) item { LikelyBanner(likely.size) { reviewing = true } }
            items(shown, key = { it.row.position }) { song ->
                SongRow(
                    song,
                    onClick = {
                        val start = shown.filter { it.queueSong != null }.indexOf(song)
                        if (start >= 0) player.playSongs(playable, start = start, origin = origin)
                    },
                    menu = {
                        val source = song.source
                        val trackId = (source as? Source.Library)?.trackId
                        val streamable = !song.row.isLocal && song.row.isPlayable
                        val queueSong = song.queueSong
                        SongMenu(
                            SongRef(
                                song.row.title,
                                trackId = trackId,
                                spotifyUri = song.row.uri,
                                artist = song.row.artists.firstOrNull()
                            ),
                            onPlayNext = queueSong?.let { { player.playNextSongs(listOf(it), origin) } },
                            onAddToQueue = queueSong?.let { { player.addSongsToQueue(listOf(it), origin) } },
                            addSongs = queueSong?.let { listOf(it) },
                            onUseLibraryFile = { choosingFor = song.row.uri },
                            alwaysStream = song.row.decision == MatchDecisionEntity.SPOTIFY,
                            onAlwaysStream = {
                                if (song.row.decision == MatchDecisionEntity.SPOTIFY) {
                                    viewModel.playlists.forgetDecision(song.row.uri)
                                } else {
                                    viewModel.playlists.keepStreaming(song.row.uri)
                                }
                            }.takeIf { streamable },
                            onOpenInSpotify = { SpotifyUris.open(context, song.row.uri) }.takeIf { !song.row.isLocal }
                        )
                    }
                )
            }
            if (searching && search.isNotBlank() && shown.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.playlist_search_nothing),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    )
                }
            }
            if (p.itemsHidden) {
                item {
                    Text(
                        stringResource(R.string.playlist_hidden),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    )
                }
            }
        }
    }

    if (reviewing) {
        LikelySheet(
            likely,
            onLibrary = { song -> song.row.trackId?.let { viewModel.playlists.playFromLibrary(song.row.uri, it) } },
            onStream = { song -> viewModel.playlists.keepStreaming(song.row.uri) },
            onDismiss = { reviewing = false }
        )
    }
    choosingFor?.let { uri ->
        val song = songs.firstOrNull { it.row.uri == uri }
        if (song == null) {
            choosingFor = null
        } else {
            ChooseFileSheet(
                song,
                onChoose = { trackId ->
                    viewModel.playlists.playFromLibrary(uri, trackId)
                    choosingFor = null
                },
                onAutomatic = {
                    viewModel.playlists.forgetDecision(uri)
                    choosingFor = null
                },
                onDismiss = { choosingFor = null }
            )
        }
    }
}

@Composable
private fun Header(
    playlist: SpotifyPlaylistEntity,
    songs: Int,
    library: Int,
    /** Songs that can play (from the files or Spotify), as shown. */
    playable: Int,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    /** `null`: the chip isn't offered (every song plays from the library). */
    libraryOnly: Boolean?,
    onLibraryOnly: (Boolean) -> Unit
) {
    val liked = playlist.id == SpotifyPlaylistEntity.LIKED_SONGS
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
    ) {
        Cover(
            null,
            RoundedCornerShape(28.dp),
            Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f),
            imageUrl = playlist.imageUrl,
            placeholder = if (liked) R.drawable.ic_favorite else R.drawable.ic_queue_music
        )
        Text(
            playlistName(playlist),
            style = MaterialTheme.typography.headlineSmallEmphasized,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp)
        )
        if (!playlist.owned && playlist.ownerName != null) {
            Text(
                stringResource(R.string.playlist_by, playlist.ownerName),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!playlist.itemsHidden) {
            Text(
                if (songs == 0) {
                    stringResource(R.string.playlist_empty)
                } else {
                    pluralStringResource(R.plurals.playlist_from_library, songs, library, songs)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp)
            ) {
                Button(onClick = onPlay, enabled = playable > 0) {
                    Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null)
                    Text(stringResource(R.string.album_play), modifier = Modifier.padding(start = 8.dp))
                }
                FilledTonalButton(onClick = onShuffle, enabled = playable > 0) {
                    Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null)
                    Text(stringResource(R.string.album_shuffle), modifier = Modifier.padding(start = 8.dp))
                }
            }
            if (libraryOnly != null) {
                FilterChip(
                    selected = libraryOnly,
                    onClick = { onLibraryOnly(!libraryOnly) },
                    label = { Text(stringResource(R.string.playlist_library_only)) },
                    leadingIcon = if (libraryOnly) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                    } else {
                        null
                    }
                )
            }
        }
        Spacer(Modifier.size(16.dp))
    }
}

@Composable
private fun LikelyBanner(count: Int, onReview: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
        ) {
            Text(
                pluralStringResource(R.plurals.likely_banner, count, count),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onReview) { Text(stringResource(R.string.likely_review)) }
        }
    }
}

@Composable
private fun SongRow(song: PlaylistSong, onClick: () -> Unit, menu: @Composable () -> Unit) {
    val row = song.row
    val coverKey = row.trackCoverKey.takeIf { song.source.playsFromLibrary }
    ListItem(
        modifier = Modifier.clickable(enabled = song.source !is Source.Unavailable, onClick = onClick)
            .alpha(if (song.source is Source.Unavailable) 0.38f else 1f),
        leadingContent = { Cover(coverKey, RoundedCornerShape(8.dp), Modifier.size(44.dp), imageUrl = row.imageUrl) },
        supportingContent = {
            Text(row.artists.joinToString(", "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceBadge(song.source)
                Text(formatDuration(row.durationMs))
                menu()
            }
        }
    ) { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
