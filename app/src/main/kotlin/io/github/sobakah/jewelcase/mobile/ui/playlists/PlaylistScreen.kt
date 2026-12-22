package io.github.sobakah.jewelcase.mobile.ui.playlists

import android.app.Application
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyEdits
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyRemoval
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.ChosenMark
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.SelectionBar
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SongSelection
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPage
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPageLayout
import io.github.sobakah.jewelcase.mobile.ui.components.ItemMenu
import io.github.sobakah.jewelcase.mobile.ui.components.PictureChoice
import io.github.sobakah.jewelcase.mobile.ui.components.SheenHeader
import io.github.sobakah.jewelcase.mobile.ui.components.SortMenu
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.rememberDragReorder
import io.github.sobakah.jewelcase.mobile.ui.components.sheenBarColors
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.covers.coverBitmap
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.rememberCopy
import io.github.sobakah.jewelcase.mobile.ui.rememberSongSelection
import io.github.sobakah.jewelcase.mobile.ui.songClicks
import io.github.sobakah.jewelcase.mobile.ui.songRowColors
import java.io.IOException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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

/** The *Likely* songs to answer about, each once: an answer is the song's, however often the playlist has it. */
fun likelySongs(songs: List<PlaylistSong>): List<PlaylistSong> =
    songs.filter { it.source is Source.Likely }.distinctBy { it.row.uri }

/**
 * The songs the page shows: while they're arranged (*Change Order on Spotify*) all of them in
 * Spotify's order, since a drop is a move between Spotify's positions; otherwise only those in
 * the library ([libraryOnly]), sorted, and matching [search].
 */
fun shownSongs(
    songs: List<PlaylistSong>,
    arranging: Boolean,
    libraryOnly: Boolean,
    sort: PlaylistSongSort,
    search: String?
): List<PlaylistSong> {
    if (arranging) return songs.sortedBy { it.row.position }
    val byRow = songs.associateBy { it.row.position }
    val rows = (if (libraryOnly) songs.filter { it.source.playsFromLibrary } else songs).map { it.row }
    return sortedPlaylistSongs(rows, sort)
        .filter { search == null || matchesPlaylistSearch(it, search) }
        .mapNotNull { byRow[it.position] }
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

/** A playlist's sorts and their names: its ⋮ sort menu, and the default in Settings. */
val PlaylistSongSortChoices = listOf(
    PlaylistSongSort.Custom to R.string.sort_spotify,
    PlaylistSongSort.Title to R.string.sort_title,
    PlaylistSongSort.Artist to R.string.sort_artist,
    PlaylistSongSort.Album to R.string.sort_album,
    PlaylistSongSort.Added to R.string.sort_added_oldest,
    PlaylistSongSort.AddedReversed to R.string.sort_added_newest,
    PlaylistSongSort.Duration to R.string.sort_length
)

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
        combine(container.settings.playlistSongSorts, container.settings.playlistSongSortDefault) { sorts, default ->
            sorts[playlistId] ?: default
        }
            .stateIn(viewModelScope, SharingStarted.Eagerly, PlaylistSongSort.Custom)

    fun setSort(sort: PlaylistSongSort) {
        viewModelScope.launch { container.settings.setPlaylistSongSort(playlistId, sort) }
    }

    fun setLibraryOnly(on: Boolean) {
        viewModelScope.launch { container.settings.setLibraryOnly(playlistId, on) }
    }

    // Changing it on Spotify (DESIGN.md §5.5) ---------------------------------------------------

    private val edits = container.spotifyEdits

    /** The account's id: only the owner renames a playlist. */
    val userId: StateFlow<String?> = container.settings.spotifyUser.map { it?.first }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Changes waiting to be sent, and whether they go out now. */
    val waiting: StateFlow<Int> = container.spotifyDao.waiting().map { all ->
        all.firstOrNull { it.playlistId == playlistId }?.waiting ?: 0
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val sending: StateFlow<Boolean> = edits.sending.map { it == playlistId }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** [busy] when its changes are going out right now (try again in a moment). */
    private fun change(busy: () -> Unit, edit: suspend () -> SpotifyEdits.Edit) {
        viewModelScope.launch { if (edit() == SpotifyEdits.Edit.Busy) busy() }
    }

    fun remove(position: Int, busy: () -> Unit) = change(busy) { edits.remove(playlistId, position) }

    /** Several songs (the chosen ones): from the last place up, so the others' places stay. */
    fun removeAll(positions: Collection<Int>, busy: () -> Unit) {
        viewModelScope.launch {
            for (position in positions.sortedDescending()) {
                if (edits.remove(playlistId, position) == SpotifyEdits.Edit.Busy) return@launch busy()
            }
        }
    }
    fun move(from: Int, to: Int, busy: () -> Unit) = change(busy) { edits.move(playlistId, from, to) }
    fun rename(name: String, busy: () -> Unit) = change(busy) { edits.rename(playlistId, name.trim()) }

    /** *Change Cover…*: the picture goes to Spotify (its image shows after the next read). */
    fun changeCover(picture: Uri, failed: () -> Unit) =
        sendCover(failed) { container.playlistCovers.forSpotify(picture) }

    /** One of its albums' covers as its cover (*Change Cover…*'s sheet). */
    fun changeCover(choice: PictureChoice, failed: () -> Unit) = sendCover(failed) {
        val bitmap = coverBitmap(getApplication(), choice.coverKey, choice.url) ?: throw IOException("not loaded")
        container.playlistCovers.forSpotify(bitmap)
    }

    private fun sendCover(failed: () -> Unit, jpeg: suspend () -> ByteArray) {
        viewModelScope.launch {
            try {
                edits.cover(playlistId, jpeg())
            } catch (e: IOException) {
                Log.w("JcPlaylists", "cover not made: $e")
                failed()
            }
        }
    }

    fun removeFromSpotify(keep: Boolean, done: (SpotifyRemoval.Result) -> Unit) {
        viewModelScope.launch { done(container.spotifyRemoval.remove(playlistId, keep)) }
    }

    /** *Change Order on Spotify*: moves wait until Done. */
    fun hold(on: Boolean) = edits.hold(playlistId, on)

    override fun onCleared() {
        // Leaving the page ends the arranging: its moves go out.
        edits.hold(playlistId, false)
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
    val userId by viewModel.userId.collectAsStateWithLifecycle()
    val waiting by viewModel.waiting.collectAsStateWithLifecycle()
    val sendingNow by viewModel.sending.collectAsStateWithLifecycle()
    var arranging by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val resources = LocalResources.current
    val coverFailed = stringResource(R.string.local_playlist_cover_failed)
    var choosingCover by rememberSaveable { mutableStateOf(false) }
    val coverNotUsed = { Toast.makeText(context, coverFailed, Toast.LENGTH_SHORT).show() }
    // One's own or collaborative, its songs readable: changed here and on Spotify.
    val editable = p.owned && !p.itemsHidden && p.id != SpotifyPlaylistEntity.LIKED_SONGS
    // The owner's own (not a collaborative one of someone else's): renamed, a cover of one's own.
    val ownPlaylist = editable && p.ownerId != null && p.ownerId == userId
    val busyText = stringResource(R.string.playlist_busy, p.name)
    val busy = { Toast.makeText(context, busyText, Toast.LENGTH_SHORT).show() }

    val fromLibrary = songs.filter { it.source.playsFromLibrary }
    val likely = likelySongs(songs)
    val shown = shownSongs(songs, arranging, libraryOnly, sort, search.takeIf { searching })
    val playable = shown.mapNotNull { it.queueSong }
    val origin = "playlist:${p.id}"
    // Songs chosen with a long press (their places); not while the order is changed.
    val selection = rememberSongSelection<Int>()
    LaunchedEffect(arranging) { if (arranging) selection.clear() }
    val chosen = shown.filter { it.row.position in selection.keys }
    val listState = rememberLazyListState()
    val reorder = rememberDragReorder<PlaylistSong>(listState, keyOf = { it.row.position })
    val rows = if (arranging) {
        reorder.rows(shown) { from, to ->
            viewModel.move(shown[from].row.position, shown[to].row.position, busy)
        }
    } else {
        shown
    }

    CoverPage(null, p.imageUrl) { sheen ->
        val actions = LocalSongActions.current
        CoverPageLayout(listState.canScrollBackward, bar = {
            if (selection.active && !arranging) {
                val songs = chosen.mapNotNull { it.queueSong }
                SelectionBar(
                    selection.keys.size,
                    onClose = selection::clear,
                    onPlayNext = { player.playNextSongs(songs, origin) }.takeIf { songs.isNotEmpty() },
                    onAddToQueue = { player.addSongsToQueue(songs, origin) }.takeIf { songs.isNotEmpty() },
                    onAddToPlaylist = actions?.let { act ->
                        { act.addToPlaylist(songs) }
                    }?.takeIf { songs.isNotEmpty() },
                    onRemove = { viewModel.removeAll(chosen.map { it.row.position }, busy) }.takeIf { editable }
                )
            } else {
                TopAppBar(
                    colors = sheenBarColors(),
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
                        if (arranging) {
                            // Spotify's order, all songs: no search or sort while the songs are dragged.
                        } else if (searching) {
                            IconButton(onClick = {
                                searching = false
                                search = ""
                            }) {
                                Icon(
                                    painterResource(R.drawable.ic_close),
                                    stringResource(R.string.playlist_search_close)
                                )
                            }
                        } else {
                            IconButton(onClick = { searching = true }) {
                                Icon(painterResource(R.drawable.ic_search), stringResource(R.string.playlist_search))
                            }
                        }
                        if (!arranging) {
                            SortMenu(
                                PlaylistSongSortChoices,
                                sort,
                                viewModel::setSort
                            )
                        }
                        val copy = rememberCopy()
                        ItemMenu(
                            onPlayNext = { player.playNextSongs(playable, origin) }.takeIf { playable.isNotEmpty() },
                            onAddToQueue = {
                                player.addSongsToQueue(playable, origin)
                            }.takeIf { playable.isNotEmpty() },
                            onOpenInSpotify = { SpotifyUris.open(context, "spotify:playlist:${p.id}") }
                                .takeIf { p.id != SpotifyPlaylistEntity.LIKED_SONGS },
                            onCopyTitle = { copy(p.name) },
                            onDuplicate = {
                                viewModel.duplicate { open(PageKey.LocalPlaylistPage(it)) }
                            }.takeIf { songs.isNotEmpty() },
                            onChangeOrder = {
                                viewModel.setSort(PlaylistSongSort.Custom)
                                viewModel.setLibraryOnly(false)
                                searching = false
                                search = ""
                                viewModel.hold(true)
                                arranging = true
                            }.takeIf { editable && !arranging && songs.size > 1 },
                            onRenameOnSpotify = { renaming = true }.takeIf { ownPlaylist },
                            onChangeCover = { choosingCover = true }.takeIf { ownPlaylist },
                            onRemoveFromSpotify = {
                                removing = true
                            }.takeIf { p.id != SpotifyPlaylistEntity.LIKED_SONGS }
                        )
                    }
                )
            }
            if (arranging) {
                ArrangeBanner(sending = sendingNow) {
                    arranging = false
                    viewModel.hold(false)
                }
            }
        }) { top ->
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = top)) {
                item {
                    SheenHeader(sheen) {
                        Header(
                            p,
                            songs = songs.size,
                            library = fromLibrary.size,
                            playable = playable.size,
                            onPlay = { player.playSongs(playable, origin = origin) },
                            onShuffle = { player.playSongs(playable, origin = origin, shuffle = true) },
                            libraryOnly = libraryOnly.takeIf { fromLibrary.size < songs.size || it },
                            onLibraryOnly = viewModel::setLibraryOnly,
                            coverModifier = Modifier.sheenCover().then(
                                if (ownPlaylist) {
                                    Modifier.clip(RoundedCornerShape(28.dp)).clickable(
                                        onClickLabel = stringResource(R.string.local_playlist_change_cover),
                                        role = Role.Button
                                    ) { choosingCover = true }
                                } else {
                                    Modifier
                                }
                            )
                        )
                    }
                }
                if (sendingNow || waiting > 0) {
                    item(key = "changes") {
                        Text(
                            if (sendingNow) {
                                stringResource(R.string.playlist_changes_sending)
                            } else {
                                pluralStringResource(R.plurals.playlist_changes_waiting, waiting, waiting)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        )
                    }
                }
                if (likely.isNotEmpty() && !libraryOnly) item { LikelyBanner(likely.size) { reviewing = true } }
                items(rows, key = { it.row.position }) { song ->
                    val queueSong = song.queueSong
                    SwipeToQueue(
                        queueSong?.takeIf { !arranging }?.let { q -> { player.addSongsToQueue(listOf(q), origin) } },
                        modifier = with(reorder) {
                            (if (reorder.isDragged(song.row.position)) Modifier else Modifier.animateItem())
                                .draggedRow(song.row.position)
                        }
                    ) {
                        SongRow(
                            song,
                            selection = selection.takeIf { !arranging },
                            dragHandle = if (arranging) {
                                with(reorder) {
                                    Modifier.dragHandle(song.row.position)
                                }
                            } else {
                                null
                            },
                            onClick = {
                                val start = shown.filter { it.queueSong != null }.indexOf(song)
                                if (start >= 0) player.playSongs(playable, start = start, origin = origin)
                            },
                            menu = {
                                val source = song.source
                                val trackId = (source as? Source.Library)?.trackId
                                val streamable = !song.row.isLocal && song.row.isPlayable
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
                                    onOpenInSpotify = {
                                        SpotifyUris.open(context, song.row.uri)
                                    }.takeIf { !song.row.isLocal },
                                    onRemoveFromPlaylist = {
                                        viewModel.remove(song.row.position, busy)
                                    }.takeIf { editable },
                                    coverKey = song.row.trackCoverKey.takeIf { song.source.playsFromLibrary },
                                    imageUrl = song.row.imageUrl,
                                    source = song.source
                                )
                            }
                        )
                    }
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
    }

    if (choosingCover) {
        PlaylistCoverSheet(
            albums = albumCovers(
                songs.map { (it.row.trackCoverKey.takeIf { _ -> it.source.playsFromLibrary }) to it.row.imageUrl }
            ),
            automatic = null,
            own = null,
            onAutomatic = {},
            onAlbum = { viewModel.changeCover(it, coverNotUsed) },
            onPhoto = { viewModel.changeCover(it, coverNotUsed) },
            onDismiss = { choosingCover = false }
        )
    }
    if (removing) {
        RemoveFromSpotifyDialog(
            p.name,
            own = p.ownerId != null && p.ownerId == userId,
            keepOffered = !p.itemsHidden && songs.isNotEmpty(),
            onDismiss = { removing = false }
        ) { keep ->
            removing = false
            viewModel.removeFromSpotify(keep) { result ->
                Toast.makeText(context, resources.getString(removalSaid(result), p.name), Toast.LENGTH_LONG).show()
                if (result == SpotifyRemoval.Result.Removed) back()
            }
        }
    }
    if (renaming) {
        PlaylistNameDialog(
            R.string.playlist_rename_spotify_title,
            p.name,
            R.string.local_playlist_rename_confirm,
            { renaming = false }
        ) {
            renaming = false
            viewModel.rename(it, busy)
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
    onLibraryOnly: (Boolean) -> Unit,
    coverModifier: Modifier = Modifier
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
            Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).then(coverModifier),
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
private fun SongRow(
    song: PlaylistSong,
    modifier: Modifier = Modifier,
    /** Songs chosen with a long press (`null` while the order is changed). */
    selection: SongSelection<Int>? = null,
    /** *Change Order on Spotify*: the row's handle. */
    dragHandle: Modifier? = null,
    onClick: () -> Unit,
    menu: @Composable () -> Unit
) {
    val row = song.row
    val coverKey = row.trackCoverKey.takeIf { song.source.playsFromLibrary }
    val chosen = selection != null && row.position in selection.keys
    ListItem(
        modifier = modifier
            .then(
                if (dragHandle == null) {
                    Modifier.songClicks(
                        selection,
                        row.position,
                        enabled = song.source !is Source.Unavailable,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .alpha(if (song.source is Source.Unavailable) 0.38f else 1f),
        colors = songRowColors(chosen),
        leadingContent = {
            ChosenMark(chosen) {
                Cover(coverKey, RoundedCornerShape(8.dp), Modifier.size(44.dp), imageUrl = row.imageUrl)
            }
        },
        supportingContent = {
            Text(row.artists.joinToString(", "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceBadge(song.source)
                Text(formatDuration(row.durationMs))
                if (dragHandle == null) {
                    menu()
                } else {
                    Icon(
                        painterResource(R.drawable.ic_drag_handle),
                        stringResource(R.string.player_reorder),
                        modifier = dragHandle.size(24.dp)
                    )
                }
            }
        }
    ) { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** *Change Order on Spotify*: what to do, and Done (Jewelcase's banner). */
@Composable
private fun ArrangeBanner(sending: Boolean, onDone: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Text(
            stringResource(R.string.playlist_arrange_banner),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onDone, enabled = !sending) {
            Text(stringResource(if (sending) R.string.playlist_arrange_sending else R.string.playlist_arrange_done))
        }
    }
}
