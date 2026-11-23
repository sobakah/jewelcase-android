package io.github.sobakah.jewelcase.mobile.ui.library

import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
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
import io.github.sobakah.jewelcase.mobile.library.matchesWords
import io.github.sobakah.jewelcase.mobile.sync.SyncController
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
    val desktopSync = (LocalContext.current.applicationContext as JewelcaseApplication).container.desktopSync
    val syncFolder by (LocalContext.current.applicationContext as JewelcaseApplication).container.settings.syncFolder
        .collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    val resources = LocalResources.current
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
    // The tab's own search (null: closed); switching between Albums and Artists closes it.
    var query by rememberSaveable(view) { mutableStateOf<String?>(null) }
    BackHandler(enabled = query != null) { query = null }
    val asList by viewModel.albumsAsList.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        val albumSort by viewModel.albumSort.collectAsStateWithLifecycle()
        val artistSort by viewModel.artistSort.collectAsStateWithLifecycle()
        LibraryTopBar(
            query = query,
            onQuery = { query = it },
            searchHint = stringResource(
                if (view ==
                    0
                ) {
                    R.string.library_search_albums
                } else {
                    R.string.library_search_artists
                }
            ),
            onRescan = viewModel::rescan,
            onSettings = openSettings,
            onStatistics = { open(PageKey.StatisticsPage) },
            onSync = {
                desktopSync.syncNow { state ->
                    Toast.makeText(context, syncSaid(resources, state), Toast.LENGTH_SHORT).show()
                }
            }.takeIf { syncFolder != null }
        ) {
            if (view == 0) {
                IconButton(onClick = { viewModel.setAlbumsAsList(!asList) }) {
                    Icon(
                        painterResource(if (asList) R.drawable.ic_grid_view else R.drawable.ic_view_list),
                        stringResource(if (asList) R.string.library_show_grid else R.string.library_show_list)
                    )
                }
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
                    val albums = viewModel.albums.collectAsStateWithLifecycle().value
                    val q = query.orEmpty()
                    AlbumGrid(
                        albums?.filter { matchesWords(q, listOf(it.title, it.artistCredit)) },
                        open,
                        asList = asList,
                        emptyText = if (q.isBlank()) null else stringResource(R.string.library_no_matches)
                    ) {
                        val found = saved.filter { matchesWords(q, listOf(it.name) + it.artists) }
                        savedAlbumsShelf(found, shown, viewModel::toggleSpotifyAlbums, open, asList)
                    }
                }

                else -> {
                    val followed by viewModel.followedArtists.collectAsStateWithLifecycle()
                    val shown by viewModel.showSpotifyArtists.collectAsStateWithLifecycle()
                    val needsPermission by viewModel.needsFollowPermission.collectAsStateWithLifecycle()
                    val q = query.orEmpty()
                    ArtistList(
                        viewModel.artists.collectAsStateWithLifecycle().value?.filter {
                            matchesWords(q, listOf(it.name))
                        },
                        open,
                        emptyText = if (q.isBlank()) null else stringResource(R.string.library_no_matches)
                    ) {
                        val found = followed.filter { matchesWords(q, listOf(it.name)) }
                        followedArtistsShelf(found, needsPermission, shown, viewModel::toggleSpotifyArtists, open)
                    }
                }
            }
        }
        // At the bottom, above the player, where the thumb is (the owner's choice).
        ViewSwitcher(view, onSelect = { view = it })
    }
}

/**
 * The Library's bar: its title, or the open search's field (with Back to close it); the
 * search, the view's own buttons ([actions]: sort, grid or list) and the menu.
 */
@Composable
private fun LibraryTopBar(
    query: String?,
    onQuery: (String?) -> Unit,
    searchHint: String,
    onRescan: () -> Unit,
    onSettings: () -> Unit,
    onStatistics: () -> Unit,
    /** With a sync folder set: the desktop sync now. */
    onSync: (() -> Unit)?,
    actions: @Composable () -> Unit
) {
    var menu by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    TopAppBar(
        title = {
            if (query == null) {
                Text(stringResource(R.string.nav_library))
            } else {
                TextField(
                    value = query,
                    onValueChange = { onQuery(it) },
                    placeholder = { Text(searchHint, maxLines = 1) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        },
        navigationIcon = {
            if (query != null) {
                IconButton(onClick = { onQuery(null) }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.library_search_close))
                }
            }
        },
        actions = {
            if (query == null) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_search), searchHint)
                }
            } else if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_clear))
                }
            }
            actions()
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
                    onSync?.let { sync ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_sync)) },
                            onClick = {
                                menu = false
                                sync()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.stats_title)) },
                        onClick = {
                            menu = false
                            onStatistics()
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

/** The library's albums as a cover grid, or a list ([asList]: one column of rows). */
@Composable
fun AlbumGrid(
    albums: List<AlbumEntity>?,
    open: (PageKey) -> Unit,
    modifier: Modifier = Modifier,
    asList: Boolean = false,
    /** Instead of "No albums" (a search found nothing). */
    emptyText: String? = null,
    /** What follows the library's albums (Spotify's saved albums, CONCEPT.md §9.8). */
    after: LazyGridScope.() -> Unit = {}
) {
    if (albums == null) return
    if (albums.isEmpty() && emptyText == null) {
        EmptyHint(stringResource(R.string.library_no_albums))
        return
    }
    LazyVerticalGrid(
        columns = if (asList) GridCells.Fixed(1) else GridCells.Adaptive(minSize = 156.dp),
        contentPadding = if (asList) PaddingValues(vertical = 8.dp) else PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (asList) 0.dp else 16.dp),
        modifier = modifier.fillMaxSize()
    ) {
        if (albums.isEmpty() && emptyText != null) {
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyHint(emptyText) }
        }
        items(albums, key = { it.key }) { album ->
            if (asList) {
                AlbumRow(
                    album.coverKey,
                    null,
                    album.title,
                    listOfNotNull(album.artistCredit, album.year?.toString()).joinToString(" · ")
                ) {
                    open(PageKey.AlbumPage(album.key))
                }
            } else {
                AlbumTile(album, open)
            }
        }
        after()
    }
}

/** An album in a grid: cover, title, artist; opens the album page. */
@Composable
fun AlbumTile(album: AlbumEntity, open: (PageKey) -> Unit) =
    AlbumTile(album.coverKey, null, album.title, album.artistCredit) { open(PageKey.AlbumPage(album.key)) }

/** An album in a list: a small cover, the title and a line under it; the library's and Spotify's. */
@Composable
fun AlbumRow(coverKey: String?, imageUrl: String?, title: String, details: String, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Cover(coverKey, RoundedCornerShape(8.dp), Modifier.size(56.dp), imageUrl = imageUrl) },
        supportingContent = { Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.clickable(onClick = onClick)
    ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** The album tile's look, the same for the library's albums and Spotify's. */
@Composable
fun AlbumTile(coverKey: String?, imageUrl: String?, title: String, subtitle: String, onClick: () -> Unit) {
    // Its own label, so TalkBack names a tile whose title is scrolled out of sight too.
    Column(Modifier.clickable(onClick = onClick).semantics { contentDescription = "$title, $subtitle" }) {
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
private fun ArtistList(
    artists: List<ArtistRow>?,
    open: (PageKey) -> Unit,
    /** Instead of "No album artists" (a search found nothing). */
    emptyText: String? = null,
    after: LazyListScope.() -> Unit = {}
) {
    if (artists == null) return
    if (artists.isEmpty() && emptyText == null) {
        EmptyHint(stringResource(R.string.library_no_artists))
        return
    }
    // Their pictures from Deezer, once while the app runs (with Online on; ArtistPictures).
    val pictures = (LocalContext.current.applicationContext as JewelcaseApplication).container.artistPictures
    LaunchedEffect(pictures) { pictures.lookUpAll() }
    LazyColumn(Modifier.fillMaxSize()) {
        if (artists.isEmpty() && emptyText != null) item { EmptyHint(emptyText) }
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
fun ArtistHeader(
    name: String,
    imageUrl: String?,
    details: String?,
    credit: String? = null,
    /** The library's artists: a tap on the picture chooses another. */
    onPictureClick: (() -> Unit)? = null
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Cover(
            null,
            CircleShape,
            Modifier.size(160.dp).then(
                if (onPictureClick == null) {
                    Modifier
                } else {
                    // Named for TalkBack: "Artist Picture, button, double-tap to change picture".
                    val label = stringResource(R.string.artist_picture_title)
                    Modifier.clip(CircleShape)
                        .clickable(
                            onClickLabel = stringResource(R.string.artist_picture_change),
                            role = Role.Button,
                            onClick = onPictureClick
                        )
                        .semantics { contentDescription = label }
                }
            ),
            imageUrl = imageUrl,
            placeholder = R.drawable.ic_person
        )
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

/** How a sync from the menu went, as a toast says it (Settings' words). */
private fun syncSaid(resources: android.content.res.Resources, state: SyncController.State): String = when (state) {
    is SyncController.State.Done -> when {
        state.devices.isEmpty() -> resources.getString(R.string.settings_sync_alone)
        state.synced.isEmpty() -> resources.getString(R.string.settings_sync_all_off)
        else -> resources.getString(R.string.settings_sync_done, state.synced.joinToString(", "))
    }

    is SyncController.State.Failed -> resources.getString(R.string.settings_sync_failed, state.reason)

    else -> ""
}
