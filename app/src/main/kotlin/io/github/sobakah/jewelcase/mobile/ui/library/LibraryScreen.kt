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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import io.github.sobakah.jewelcase.mobile.ui.components.TabMenuItem
import io.github.sobakah.jewelcase.mobile.ui.components.TabTopBar
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.pressScale
import io.github.sobakah.jewelcase.mobile.ui.components.rememberPressScale
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.spotify.followedArtistsShelf
import io.github.sobakah.jewelcase.mobile.ui.spotify.savedAlbumsShelf
import kotlinx.coroutines.launch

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

    // Albums and Artists are pages, swiped between or chosen with the buttons below (the owner).
    var savedView by rememberSaveable { mutableIntStateOf(0) }
    val pager = rememberPagerState(initialPage = savedView) { 2 }
    val view = pager.currentPage
    LaunchedEffect(pager.settledPage) { savedView = pager.settledPage }
    val scope = rememberCoroutineScope()
    // The tab's own search (null: closed); switching between Albums and Artists closes it.
    var query by rememberSaveable(pager.settledPage) { mutableStateOf<String?>(null) }
    val asList by viewModel.albumsAsList.collectAsStateWithLifecycle()
    val artistsAsList by viewModel.artistsAsList.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        val albumSort by viewModel.albumSort.collectAsStateWithLifecycle()
        val artistSort by viewModel.artistSort.collectAsStateWithLifecycle()
        val searchHint = if (view == 0) R.string.library_search_albums else R.string.library_search_artists
        TabTopBar(
            title = stringResource(R.string.nav_library),
            query = query,
            onQuery = { query = it },
            searchHint = stringResource(searchHint),
            menu = listOf(TabMenuItem(R.string.library_rescan, viewModel::rescan)),
            onStatistics = { open(PageKey.StatisticsPage) },
            onSettings = openSettings
        ) {
            if (view == 0) {
                GridOrListButton(asList) { viewModel.setAlbumsAsList(!asList) }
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
                GridOrListButton(artistsAsList) { viewModel.setArtistsAsList(!artistsAsList) }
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
        HorizontalPager(pager, Modifier.weight(1f), key = { it }) { page ->
            when (page) {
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
                    ArtistGrid(
                        viewModel.artists.collectAsStateWithLifecycle().value?.filter {
                            matchesWords(q, listOf(it.name))
                        },
                        open,
                        asList = artistsAsList,
                        emptyText = if (q.isBlank()) null else stringResource(R.string.library_no_matches)
                    ) {
                        val found = followed.filter { matchesWords(q, listOf(it.name)) }
                        followedArtistsShelf(
                            found,
                            needsPermission,
                            shown,
                            viewModel::toggleSpotifyArtists,
                            open,
                            artistsAsList
                        )
                    }
                }
            }
        }
        // At the bottom, above the player, where the thumb is (the owner's choice).
        ViewSwitcher(view, onSelect = { scope.launch { pager.animateScrollToPage(it) } })
    }
}

/** Grid or list: the button shows the one it switches to. */
@Composable
private fun GridOrListButton(asList: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(if (asList) R.drawable.ic_grid_view else R.drawable.ic_view_list),
            stringResource(if (asList) R.string.library_show_grid else R.string.library_show_list)
        )
    }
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
    val press = rememberPressScale()
    Column(
        Modifier
            .pressScale(press)
            .clickable(press.interaction, ripple(), onClick = onClick)
            .semantics { contentDescription = "$title, $subtitle" }
    ) {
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

/** The library's artists as a grid of pictures, or a list ([asList]), as the albums. */
@Composable
private fun ArtistGrid(
    artists: List<ArtistRow>?,
    open: (PageKey) -> Unit,
    asList: Boolean,
    /** Instead of "No album artists" (a search found nothing). */
    emptyText: String? = null,
    after: LazyGridScope.() -> Unit = {}
) {
    if (artists == null) return
    if (artists.isEmpty() && emptyText == null) {
        EmptyHint(stringResource(R.string.library_no_artists))
        return
    }
    // Their pictures from Deezer, once while the app runs (with Online on; ArtistPictures).
    val pictures = (LocalContext.current.applicationContext as JewelcaseApplication).container.artistPictures
    LaunchedEffect(pictures) { pictures.lookUpAll() }
    LazyVerticalGrid(
        columns = if (asList) GridCells.Fixed(1) else GridCells.Adaptive(minSize = 156.dp),
        contentPadding = if (asList) PaddingValues(vertical = 8.dp) else PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (asList) 0.dp else 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (artists.isEmpty() && emptyText != null) {
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyHint(emptyText) }
        }
        items(artists, key = { it.key }) { artist ->
            if (asList) ArtistItem(artist, open) else ArtistTile(artist, open)
        }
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

/** An artist in a grid: as [ArtistItem], the picture as large as an album's cover. */
@Composable
fun ArtistTile(artist: ArtistRow, open: (PageKey) -> Unit) = ArtistTile(
    artist.name,
    pluralStringResource(R.plurals.library_album_count, artist.albumCount, artist.albumCount),
    imageUrl = artist.imageUrl
) { open(PageKey.ArtistPage(artist.key)) }

/**
 * The artist row's look, the same for the library's artists and Spotify's: as high as an
 * album's row ([AlbumRow]), the picture round.
 */
@Composable
fun ArtistItem(name: String, details: String?, imageUrl: String?, onClick: () -> Unit) {
    ListItem(
        supportingContent = details?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = {
            Cover(null, CircleShape, Modifier.size(56.dp), imageUrl = imageUrl, placeholder = R.drawable.ic_person)
        },
        modifier = Modifier.clickable(onClick = onClick)
    ) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** The artist tile's look, the same for the library's artists and Spotify's: as an album tile, round. */
@Composable
fun ArtistTile(name: String, details: String?, imageUrl: String?, onClick: () -> Unit) {
    val press = rememberPressScale()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .pressScale(press)
            .clickable(press.interaction, ripple(), onClick = onClick)
            .semantics { contentDescription = listOfNotNull(name, details).joinToString(", ") }
    ) {
        Cover(
            null,
            CircleShape,
            Modifier.fillMaxWidth().aspectRatio(1f),
            imageUrl = imageUrl,
            placeholder = R.drawable.ic_person
        )
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp)
        )
        details?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * An artist page's head, the same for the library's artists and Spotify's: the picture as a
 * large rounded square (the owner, 2026-11-25: the Library's lists keep round pictures, so the
 * page stands apart), the name, a line under it ([details]), where the picture is from
 * ([credit]), and [below] (the artist's text and links). [pictureModifier] marks the picture
 * for the page's sheen.
 */
@Composable
fun ArtistHeader(
    name: String,
    imageUrl: String?,
    details: String?,
    credit: String? = null,
    /** The library's artists: a tap on the picture chooses another. */
    onPictureClick: (() -> Unit)? = null,
    pictureModifier: Modifier = Modifier,
    below: @Composable () -> Unit = {}
) {
    val shape = RoundedCornerShape(28.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Cover(
            null,
            shape,
            Modifier.widthIn(max = 260.dp).fillMaxWidth(0.66f).aspectRatio(1f).then(pictureModifier).then(
                if (onPictureClick == null) {
                    Modifier
                } else {
                    // Named for TalkBack: "Artist Picture, button, double-tap to change picture".
                    val label = stringResource(R.string.artist_picture_title)
                    Modifier.clip(shape)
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
        below()
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
