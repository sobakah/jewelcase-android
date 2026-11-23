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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.AlbumSort
import io.github.sobakah.jewelcase.mobile.library.ArtistSort
import io.github.sobakah.jewelcase.mobile.library.Library
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistRow
import io.github.sobakah.jewelcase.mobile.library.db.TrackRow
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.components.SortMenu
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.spotify.followedArtistsShelf
import io.github.sobakah.jewelcase.mobile.ui.spotify.savedAlbumsShelf

/** The phone's shared Music folder, where the picker opens (DESIGN.md §4.1). */
private val musicFolderUri = DocumentsContract.buildDocumentUri(
    "com.android.externalstorage.documents",
    "primary:${Environment.DIRECTORY_MUSIC}"
)

/** Rounded covers in grids and lists (DESIGN.md §7.1). */
val CoverShape = RoundedCornerShape(16.dp)

/** The Library tab's home: Albums or Artists (DESIGN.md §7.2). */
@Composable
fun LibraryScreen(open: (PageKey) -> Unit, openSettings: () -> Unit, viewModel: LibraryViewModel = viewModel()) {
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
        val albumSort by viewModel.albumSort.collectAsStateWithLifecycle()
        val artistSort by viewModel.artistSort.collectAsStateWithLifecycle()
        LibraryTopBar(onRescan = viewModel::rescan, onSettings = openSettings) {
            if (view == 0) {
                SortMenu(
                    listOf(
                        AlbumSort.Artist to R.string.sort_artist,
                        AlbumSort.Title to R.string.sort_title,
                        AlbumSort.Year to R.string.sort_year,
                        AlbumSort.Added to R.string.sort_added
                    ),
                    albumSort,
                    viewModel::setAlbumSort
                )
            } else {
                SortMenu(
                    listOf(ArtistSort.Name to R.string.sort_name, ArtistSort.Added to R.string.sort_added),
                    artistSort,
                    viewModel::setArtistSort
                )
            }
        }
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
        Box(Modifier.weight(1f)) {
            when (view) {
                0 -> {
                    val saved by viewModel.savedAlbums.collectAsStateWithLifecycle()
                    val shown by viewModel.showSpotifyAlbums.collectAsStateWithLifecycle()
                    AlbumGrid(viewModel.albums.collectAsStateWithLifecycle().value, open) {
                        savedAlbumsShelf(saved, shown, viewModel::toggleSpotifyAlbums, open)
                    }
                }

                else -> {
                    val followed by viewModel.followedArtists.collectAsStateWithLifecycle()
                    val shown by viewModel.showSpotifyArtists.collectAsStateWithLifecycle()
                    val needsPermission by viewModel.needsFollowPermission.collectAsStateWithLifecycle()
                    ArtistList(viewModel.artists.collectAsStateWithLifecycle().value, open) {
                        followedArtistsShelf(followed, needsPermission, shown, viewModel::toggleSpotifyArtists, open)
                    }
                }
            }
        }
        // At the bottom, above the player, where the thumb is (the owner's choice).
        ViewSwitcher(view, onSelect = { view = it })
    }
}

@Composable
private fun LibraryTopBar(onRescan: () -> Unit, onSettings: () -> Unit, sort: @Composable () -> Unit) {
    var menu by rememberSaveable { mutableStateOf(false) }
    TopAppBar(
        title = { Text(stringResource(R.string.nav_library)) },
        actions = {
            sort()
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
                        text = { Text(stringResource(R.string.settings_title)) },
                        onClick = {
                            menu = false
                            onSettings()
                        }
                    )
                }
            }
        }
    )
}

/** Albums / Artists as a connected button group. */
@Composable
private fun ViewSwitcher(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf(R.string.library_albums, R.string.library_artists)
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
fun AlbumGrid(
    albums: List<AlbumEntity>?,
    open: (PageKey) -> Unit,
    modifier: Modifier = Modifier,
    /** What follows the library's albums (Spotify's saved albums, CONCEPT.md §9.8). */
    after: LazyGridScope.() -> Unit = {}
) {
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
        items(albums, key = { it.key }) { album -> AlbumTile(album, open) }
        after()
    }
}

/** An album in a grid: cover, title, artist; opens the album page. */
@Composable
fun AlbumTile(album: AlbumEntity, open: (PageKey) -> Unit) =
    AlbumTile(album.coverKey, null, album.title, album.artistCredit) { open(PageKey.AlbumPage(album.key)) }

/** The album tile's look, the same for the library's albums and Spotify's. */
@Composable
fun AlbumTile(coverKey: String?, imageUrl: String?, title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Cover(coverKey, CoverShape, Modifier.fillMaxWidth().aspectRatio(1f), imageUrl = imageUrl)
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp)
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArtistList(artists: List<ArtistRow>?, open: (PageKey) -> Unit, after: LazyListScope.() -> Unit = {}) {
    if (artists == null) return
    if (artists.isEmpty()) {
        EmptyHint(stringResource(R.string.library_no_artists))
        return
    }
    // Their pictures from Deezer, once while the app runs (with Online on; ArtistPictures).
    val pictures = (LocalContext.current.applicationContext as JewelcaseApplication).container.artistPictures
    LaunchedEffect(pictures) { pictures.lookUpAll() }
    LazyColumn(Modifier.fillMaxSize()) {
        items(artists, key = { it.key }) { artist -> ArtistItem(artist, open) }
        after()
    }
}

/** An artist in a list: their picture, the name and how many albums; opens the artist page. */
@Composable
fun ArtistItem(artist: ArtistRow, open: (PageKey) -> Unit) = ArtistItem(
    artist.name,
    pluralStringResource(R.plurals.library_album_count, artist.albumCount, artist.albumCount),
    imageUrl = artist.imageUrl
) { open(PageKey.ArtistPage(artist.key)) }

/** The artist row's look, the same for the library's artists and Spotify's. */
@Composable
fun ArtistItem(name: String, details: String?, imageUrl: String?, onClick: () -> Unit) {
    ListItem(
        supportingContent = details?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = {
            Box(
                Modifier.size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Cover(null, CircleShape, Modifier.size(48.dp), imageUrl = imageUrl, placeholder = R.drawable.ic_person)
            }
        },
        modifier = Modifier.clickable(onClick = onClick)
    ) { Text(name) }
}

/**
 * An artist page's head, the same for the library's artists and Spotify's: the picture, the
 * name, a line under it ([details]), and where the picture is from ([credit]).
 */
@Composable
fun ArtistHeader(name: String, imageUrl: String?, details: String?, credit: String? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Cover(null, CircleShape, Modifier.size(160.dp), imageUrl = imageUrl, placeholder = R.drawable.ic_person)
        Text(
            name,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp)
        )
        for (line in listOfNotNull(details, credit)) {
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
