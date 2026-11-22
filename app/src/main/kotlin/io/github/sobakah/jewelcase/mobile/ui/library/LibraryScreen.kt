package io.github.sobakah.jewelcase.mobile.ui.library

import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistRow
import io.github.sobakah.jewelcase.mobile.library.db.TrackRow
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer

/** The phone's shared Music folder, where the picker opens (DESIGN.md §4.1). */
private val musicFolderUri = DocumentsContract.buildDocumentUri(
    "com.android.externalstorage.documents",
    "primary:${Environment.DIRECTORY_MUSIC}"
)

/** Rounded covers in grids and lists (DESIGN.md §7.1). */
val CoverShape = RoundedCornerShape(16.dp)

/** The Library tab's home: Albums, Artists or Songs (DESIGN.md §7.2). */
@Composable
fun LibraryScreen(open: (LibraryKey) -> Unit, viewModel: LibraryViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.folderChosen(uri)
    }
    val choose = { chooseFolder.launch(musicFolderUri) }

    when (val s = state) {
        Library.State.Starting -> return

        Library.State.NoFolder, Library.State.FolderLost -> {
            EmptyState(
                icon = painterResource(R.drawable.ic_library_music_filled),
                title = stringResource(R.string.library_empty_title),
                body = stringResource(
                    if (s == Library.State.FolderLost) R.string.library_folder_lost else R.string.library_empty_body
                ),
                action = { Button(onClick = choose) { Text(stringResource(R.string.library_choose_folder)) } }
            )
            return
        }

        else -> Unit
    }

    var view by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        LibraryTopBar(onRescan = viewModel::rescan, onChooseFolder = choose)
        when (val s = state) {
            is Library.State.Scanning -> LinearWavyProgressIndicator(
                progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )

            is Library.State.Failed -> Text(
                stringResource(R.string.library_scan_failed, s.reason),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            else -> Unit
        }
        ViewSwitcher(view, onSelect = { view = it })
        when (view) {
            0 -> AlbumGrid(viewModel.albums.collectAsStateWithLifecycle().value, open)
            1 -> ArtistList(viewModel.artists.collectAsStateWithLifecycle().value, open)
            else -> SongList(viewModel.songs.collectAsStateWithLifecycle().value)
        }
    }
}

@Composable
private fun LibraryTopBar(onRescan: () -> Unit, onChooseFolder: () -> Unit) {
    var menu by rememberSaveable { mutableStateOf(false) }
    TopAppBar(
        title = { Text(stringResource(R.string.nav_library)) },
        actions = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_rescan)) },
                        onClick = {
                            menu = false
                            onRescan()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_choose_other_folder)) },
                        onClick = {
                            menu = false
                            onChooseFolder()
                        }
                    )
                }
            }
        }
    )
}

/** Albums / Artists / Songs as a connected button group. */
@Composable
private fun ViewSwitcher(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf(R.string.library_albums, R.string.library_artists, R.string.library_songs_view)
    Row(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        labels.forEachIndexed { index, label ->
            ToggleButton(
                checked = selected == index,
                onCheckedChange = { onSelect(index) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton }
            ) {
                Text(stringResource(label), maxLines = 1)
            }
        }
    }
}

@Composable
fun AlbumGrid(albums: List<AlbumEntity>?, open: (LibraryKey) -> Unit, modifier: Modifier = Modifier) {
    if (albums == null) return
    if (albums.isEmpty()) {
        EmptyHint(stringResource(R.string.library_no_albums))
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxSize()
    ) {
        items(albums, key = { it.key }) { album ->
            Column(Modifier.clickable { open(LibraryKey.AlbumPage(album.key)) }) {
                Cover(album.coverKey, CoverShape, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(
                    album.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Text(
                    album.artistCredit,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ArtistList(artists: List<ArtistRow>?, open: (LibraryKey) -> Unit) {
    if (artists == null) return
    if (artists.isEmpty()) {
        EmptyHint(stringResource(R.string.library_no_artists))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(artists, key = { it.name }) { artist ->
            ListItem(
                supportingContent = {
                    Text(pluralStringResource(R.plurals.library_album_count, artist.albumCount, artist.albumCount))
                },
                leadingContent = {
                    Box(
                        Modifier.size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Cover(null, CircleShape, Modifier.size(48.dp))
                    }
                },
                modifier = Modifier.clickable { open(LibraryKey.ArtistPage(artist.name)) }
            ) { Text(artist.name) }
        }
    }
}

@Composable
private fun SongList(songs: List<TrackRow>?) {
    if (songs == null) return
    if (songs.isEmpty()) {
        EmptyHint(stringResource(R.string.library_no_songs))
        return
    }
    val player = LocalPlayer.current
    val ids = songs.map { it.id }
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
            ListItem(
                modifier = Modifier.clickable { player.play(ids, start = index, origin = "songs") },
                supportingContent = {
                    Text(
                        listOfNotNull(song.artist, song.albumTitle).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingContent = { Cover(song.coverKey, RoundedCornerShape(8.dp), Modifier.size(48.dp)) },
                trailingContent = { Text(formatDuration(song.durationMs)) }
            ) { Text(song.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
