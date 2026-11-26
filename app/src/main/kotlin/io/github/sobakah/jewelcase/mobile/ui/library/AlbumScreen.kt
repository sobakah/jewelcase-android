package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackRow
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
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
import io.github.sobakah.jewelcase.mobile.ui.components.SheenHeader
import io.github.sobakah.jewelcase.mobile.ui.components.TitleWithDot
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.sheenBarColors
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.rememberCopy
import io.github.sobakah.jewelcase.mobile.ui.rememberSongSelection
import io.github.sobakah.jewelcase.mobile.ui.songClicks
import io.github.sobakah.jewelcase.mobile.ui.songRowColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class AlbumViewModel(application: Application, albumKey: String) : AndroidViewModel(application) {
    private val dao = (application as JewelcaseApplication).container.library.dao
    val album: StateFlow<AlbumEntity?> = dao.album(albumKey).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val artistKey: StateFlow<String?> =
        dao.albumArtistKey(albumKey).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val tracks: StateFlow<List<TrackRow>> =
        dao.albumTracks(albumKey).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
}

/** An album: cover, title, artist, then its songs with disc headers (DESIGN.md §7.3). */
@Composable
fun AlbumScreen(albumKey: String, open: (PageKey) -> Unit, back: () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as Application
    val viewModel = viewModel(key = albumKey) { AlbumViewModel(app, albumKey) }
    val album by viewModel.album.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val artistKey by viewModel.artistKey.collectAsStateWithLifecycle()
    val a = album ?: return
    val player = LocalPlayer.current
    val ids = tracks.map { it.id }
    val origin = MediaIds.album(a.key)
    val multiDisc = tracks.map { it.disc }.distinct().size > 1
    // Songs chosen with a long press; the bar then acts on them all.
    val selection = rememberSongSelection<Long>()

    // The songs a playlist has (the dot after the title), updated as songs are added.
    val dao = (app as JewelcaseApplication).container.spotifyDao
    val inPlaylists by remember(ids) { dao.filesInPlaylists(ids) }.collectAsStateWithLifecycle(emptyList())
    val listed = remember(inPlaylists) { inPlaylists.toSet() }

    val listState = rememberLazyListState()
    CoverPage(a.coverKey, null) { sheen ->
        val actions = LocalSongActions.current
        val chosenIds = ids.filter { it in selection.keys }
        CoverPageLayout(listState.canScrollBackward, bar = {
            if (selection.active) {
                SelectionBar(
                    selection.keys.size,
                    onClose = selection::clear,
                    onPlayNext = { player.playNext(chosenIds, origin) },
                    onAddToQueue = { player.addToQueue(chosenIds, origin) },
                    onAddToPlaylist = actions?.let { act -> { act.addToPlaylist(chosenIds.map(QueueSong::Library)) } }
                )
            } else {
                TopAppBar(
                    colors = sheenBarColors(),
                    title = {},
                    navigationIcon = {
                        IconButton(onClick = back) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                        }
                    },
                    actions = {
                        val copy = rememberCopy()
                        val actions = LocalSongActions.current
                        ItemMenu(
                            onPlayNext = { player.playNext(ids, origin) },
                            onAddToQueue = { player.addToQueue(ids, origin) },
                            onShowArtist = artistKey?.let { key -> { open(PageKey.ArtistPage(key)) } },
                            onCopyTitle = { copy(a.title) },
                            onAddToPlaylist = actions?.let { act -> { act.addToPlaylist(ids.map(QueueSong::Library)) } }
                        )
                    }
                )
            }
        }) { top ->
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = top)) {
                item {
                    SheenHeader(sheen) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                        ) {
                            Cover(
                                a.coverKey,
                                RoundedCornerShape(28.dp),
                                Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).sheenCover()
                            )
                            Text(
                                a.title,
                                style = MaterialTheme.typography.headlineSmallEmphasized,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 16.dp)
                            )
                            a.edition?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                a.artistCredit,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                // A link: a touch target of at least 48 dp, and a button to TalkBack.
                                modifier = Modifier
                                    .clickable(enabled = artistKey != null, role = Role.Button) {
                                        artistKey?.let { open(PageKey.ArtistPage(it)) }
                                    }
                                    .heightIn(min = 48.dp)
                                    .wrapContentHeight()
                            )
                            Text(
                                albumFacts(a),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)
                            ) {
                                Button(onClick = { player.play(ids, origin = origin) }, enabled = ids.isNotEmpty()) {
                                    Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null)
                                    Text(stringResource(R.string.album_play), modifier = Modifier.padding(start = 8.dp))
                                }
                                FilledTonalButton(
                                    onClick = { player.play(ids, origin = origin, shuffle = true) },
                                    enabled = ids.isNotEmpty()
                                ) {
                                    Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null)
                                    Text(
                                        stringResource(R.string.album_shuffle),
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                var lastDisc: Int? = null
                tracks.forEach { track ->
                    if (multiDisc && track.disc != lastDisc) {
                        val disc = track.disc ?: 1
                        item(key = "disc-$disc") {
                            Text(
                                stringResource(R.string.album_disc, disc),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics {
                                    heading()
                                }
                            )
                        }
                    }
                    lastDisc = track.disc
                    val index = tracks.indexOf(track)
                    item(key = track.id) {
                        SwipeToQueue({ player.addToQueue(listOf(track.id), origin) }) {
                            AlbumTrack(
                                track,
                                showArtist = track.artist != a.artistCredit,
                                inPlaylist = track.id in listed,
                                selection = selection,
                                onClick = { player.play(ids, start = index, origin = origin) },
                                menu = {
                                    SongMenu(
                                        SongRef(track.title.orEmpty(), trackId = track.id, artist = track.artist),
                                        onPlayNext = { player.playNext(listOf(track.id), origin) },
                                        onAddToQueue = { player.addToQueue(listOf(track.id), origin) },
                                        showAlbum = false,
                                        coverKey = a.coverKey
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun albumFacts(album: AlbumEntity): String {
    val type = when (album.releaseType) {
        "single" -> stringResource(R.string.release_single)
        "ep" -> stringResource(R.string.release_ep)
        else -> stringResource(R.string.release_album)
    }
    val songs = pluralStringResource(R.plurals.library_songs, album.trackCount, album.trackCount)
    return listOfNotNull(album.year?.toString(), type, songs, formatDuration(album.durationMs)).joinToString(" · ")
}

@Composable
private fun AlbumTrack(
    track: TrackRow,
    showArtist: Boolean,
    inPlaylist: Boolean,
    selection: SongSelection<Long>,
    onClick: () -> Unit,
    menu: @Composable () -> Unit
) {
    val chosen = track.id in selection.keys
    ListItem(
        modifier = Modifier.songClicks(selection, track.id, onClick = onClick),
        colors = songRowColors(chosen),
        leadingContent = {
            if (chosen) {
                ChosenMark(true) {}
            } else {
                Text(
                    track.number?.toString() ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(min = 24.dp),
                    textAlign = TextAlign.End
                )
            }
        },
        supportingContent = if (showArtist && track.artist != null) {
            { Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatDuration(track.durationMs))
                menu()
            }
        }
    ) { TitleWithDot(track.title.orEmpty(), inPlaylist) }
}
