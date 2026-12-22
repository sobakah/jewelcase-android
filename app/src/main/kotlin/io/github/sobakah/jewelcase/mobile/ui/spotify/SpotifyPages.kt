package io.github.sobakah.jewelcase.mobile.ui.spotify

import android.app.Application
import android.content.Context
import android.text.format.DateUtils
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.library.AboutQuery
import io.github.sobakah.jewelcase.mobile.library.PopularSongs
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAlbumSong
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyException
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.ChosenMark
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.SelectionBar
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPage
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPageIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPageLayout
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.ItemMenu
import io.github.sobakah.jewelcase.mobile.ui.components.SheenHeader
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.TitleWithDot
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.sheenBarColors
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.library.AboutAsk
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumTile
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistAbout
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistAboutState
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistHeader
import io.github.sobakah.jewelcase.mobile.ui.library.PopularState
import io.github.sobakah.jewelcase.mobile.ui.library.popularSection
import io.github.sobakah.jewelcase.mobile.ui.library.stillAsking
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.rememberCopy
import io.github.sobakah.jewelcase.mobile.ui.rememberSongSelection
import io.github.sobakah.jewelcase.mobile.ui.songClicks
import io.github.sobakah.jewelcase.mobile.ui.songRowColors
import io.github.sobakah.jewelcase.mobile.words
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What asking Spotify for a page's contents came to. */
sealed interface Asked {
    data object Asking : Asked

    data object Done : Asked

    data class Failed(val reason: String) : Asked
}

/** A song of a Spotify album, with the library song it surely is (it then plays from the file). */
data class AlbumSongRow(val song: SpotifyAlbumSong, val libraryTrackId: Long?) {
    val queueSong: QueueSong?
        get() = when {
            libraryTrackId != null -> QueueSong.Library(libraryTrackId)

            song.song.isPlayable && !song.song.isLocal -> with(song.song) {
                QueueSong.Stream(uri, title, artists, album, durationMs, imageUrl)
            }

            else -> null
        }
}

class SpotifyAlbumViewModel(application: Application, private val albumId: String) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    val album: StateFlow<SpotifyAlbumEntity?> =
        container.shelfDao.album(albumId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _songs = MutableStateFlow<List<AlbumSongRow>>(emptyList())
    val songs: StateFlow<List<AlbumSongRow>> = _songs.asStateFlow()
    private val _asked = MutableStateFlow<Asked>(Asked.Asking)
    val asked: StateFlow<Asked> = _asked.asStateFlow()
    val connected: StateFlow<Boolean> = container.spotifyAccount.state
        .map { it is SpotifyAccount.State.Connected }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** *Save* (Jewelcase's): on Spotify, then here at once. */
    val saving = SpotifyLibraryToggle(viewModelScope, application)

    fun setSaved(saved: Boolean, name: String) = saving.set(saved, { container.shelves.setSaved(albumId, it) }) {
        getApplication<Application>().getString(
            if (it) R.string.spotify_album_saved else R.string.spotify_album_unsaved,
            name
        )
    }

    init {
        viewModelScope.launch {
            try {
                val list = container.shelves.albumSongs(albumId)
                // Saved in the Spotify app since the last sync? Asked once while the app runs.
                launch { container.shelves.checkSaved(albumId) }
                val matches = container.matcher.find(
                    list.map {
                        RemoteSong(
                            it.song.title,
                            it.song.artists,
                            it.song.album,
                            it.song.durationMs.coerceAtLeast(0).toULong(),
                            it.song.isrc
                        )
                    }
                )
                _songs.value = list.zip(matches) { song, match ->
                    AlbumSongRow(song, match?.takeIf { it.confidence == MatchConfidence.SURE }?.trackId)
                }
                _asked.value = Asked.Done
            } catch (e: IOException) {
                _asked.value = Asked.Failed(e.words(getApplication()))
            }
        }
    }
}

/**
 * A Spotify album (CONCEPT.md §9.8): as the library's album page, its songs read when it opens
 * (one request, kept while the app runs); songs the library surely has play from the files,
 * the rest from Spotify.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyAlbumScreen(albumId: String, open: (PageKey) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel(key = "spotify-album-$albumId") { SpotifyAlbumViewModel(app, albumId) }
    val album by viewModel.album.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val asked by viewModel.asked.collectAsStateWithLifecycle()
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val saving by viewModel.saving.busy.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val context = LocalContext.current
    val origin = "spotify-album:$albumId"
    val playable = songs.mapNotNull { it.queueSong }
    val multiDisc = songs.map { it.song.disc }.distinct().size > 1
    // Songs chosen with a long press (by place); the bar then acts on them all.
    val selection = rememberSongSelection<Int>()

    // The songs a playlist has (the dot after the title): by the song, or by the file it plays from.
    val dao = (app as JewelcaseApplication).container.spotifyDao
    val uris = songs.map { it.song.song.uri }
    val files = songs.mapNotNull { it.libraryTrackId }
    val listedSongs by remember(uris) { dao.songsInPlaylists(uris) }.collectAsStateWithLifecycle(emptyList())
    val listedFiles by remember(files) { dao.filesInPlaylists(files) }.collectAsStateWithLifecycle(emptyList())
    val listed = remember(listedSongs, listedFiles) { listedSongs.toSet() to listedFiles.toSet() }

    val listState = rememberLazyListState()
    CoverPage(null, album?.imageUrl) { sheen ->
        CoverPageLayout(listState.canScrollBackward, bar = {
            if (selection.active) {
                val chosenSongs = songs.filterIndexed { i, _ -> i in selection.keys }.mapNotNull { it.queueSong }
                val songActions = LocalSongActions.current
                SelectionBar(
                    selection.keys.size,
                    onClose = selection::clear,
                    onPlayNext = { player.playNextSongs(chosenSongs, origin) }.takeIf { chosenSongs.isNotEmpty() },
                    onAddToQueue = { player.addSongsToQueue(chosenSongs, origin) }.takeIf { chosenSongs.isNotEmpty() },
                    onAddToPlaylist = songActions?.let { act -> { act.addToPlaylist(chosenSongs) } }
                        ?.takeIf { chosenSongs.isNotEmpty() }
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
                        val actions = LocalSongActions.current
                        val copy = rememberCopy()
                        ItemMenu(
                            onPlayNext = { player.playNextSongs(playable, origin) }.takeIf { playable.isNotEmpty() },
                            onAddToQueue = {
                                player.addSongsToQueue(playable, origin)
                            }.takeIf { playable.isNotEmpty() },
                            onOpenInSpotify = { SpotifyUris.open(context, "spotify:album:$albumId") },
                            onShowArtist = album?.takeIf { it.artistIds.isNotEmpty() }?.let { a ->
                                actions?.let {
                                    {
                                        it.goToArtist(
                                            SongRef(
                                                a.name,
                                                artist = a.artists.firstOrNull(),
                                                spotifyArtistId = a.artistIds.first()
                                            )
                                        )
                                    }
                                }
                            },
                            onCopyTitle = album?.let { a -> { copy(a.name) } }
                        )
                    }
                )
            }
        }) { top ->
            val a = album
            if (a == null) {
                Box(Modifier.padding(top = top)) { AskedNote(asked) }
                return@CoverPageLayout
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = top)) {
                item {
                    SheenHeader(sheen) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                        ) {
                            Cover(
                                null,
                                RoundedCornerShape(28.dp),
                                Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).sheenCover(),
                                imageUrl = a.largeImageUrl ?: a.imageUrl
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 16.dp)
                            ) {
                                Text(
                                    a.name,
                                    style = MaterialTheme.typography.headlineSmallEmphasized,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Text(
                                a.artists.joinToString(", "),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.clickable(enabled = a.artistIds.isNotEmpty()) {
                                    open(PageKey.SpotifyArtistPage(a.artistIds.first()))
                                }
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SourceBadge(Source.Spotify(pinned = false))
                                Text(
                                    albumFacts(a),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)
                            ) {
                                Button(onClick = {
                                    player.playSongs(playable, origin = origin)
                                }, enabled = playable.isNotEmpty()) {
                                    Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null)
                                    Text(stringResource(R.string.album_play), modifier = Modifier.padding(start = 8.dp))
                                }
                                FilledTonalButton(
                                    onClick = { player.playSongs(playable, origin = origin, shuffle = true) },
                                    enabled = playable.isNotEmpty()
                                ) {
                                    Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null)
                                    Text(
                                        stringResource(R.string.album_shuffle),
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                                if (connected) {
                                    SpotifyLibraryButton(
                                        on = a.savedPosition != null,
                                        busy = saving,
                                        artist = false,
                                        onChange = { viewModel.setSaved(it, a.name) }
                                    )
                                }
                            }
                        }
                    }
                }
                if (asked != Asked.Done) item { AskedNote(asked) }
                var lastDisc: Int? = null
                songs.forEachIndexed { index, row ->
                    if (multiDisc && row.song.disc != lastDisc) {
                        item(key = "disc-${row.song.disc}") {
                            Text(
                                stringResource(R.string.album_disc, row.song.disc),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics {
                                    heading()
                                }
                            )
                        }
                    }
                    lastDisc = row.song.disc
                    item(key = "song-$index") {
                        val queueSong = row.queueSong
                        val start = songs.take(index).count { it.queueSong != null }
                        val chosen = index in selection.keys
                        SwipeToQueue(queueSong?.let { q -> { player.addSongsToQueue(listOf(q), origin) } }) {
                            ListItem(
                                modifier = Modifier.songClicks(selection, index, enabled = queueSong != null) {
                                    player.playSongs(playable, start = start, origin = origin)
                                },
                                colors = songRowColors(chosen),
                                leadingContent = {
                                    if (chosen) {
                                        ChosenMark(true) {}
                                    } else {
                                        Text(
                                            row.song.number.toString(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.widthIn(min = 24.dp),
                                            textAlign = TextAlign.End
                                        )
                                    }
                                },
                                supportingContent = row.song.song.artists.takeIf { it != a.artists }?.let {
                                    { Text(it.joinToString(", "), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                },
                                trailingContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (row.libraryTrackId == null) SourceBadge(Source.Spotify(pinned = false))
                                        Text(formatDuration(row.song.song.durationMs))
                                        val song = row.song.song
                                        SongMenu(
                                            SongRef(
                                                song.title,
                                                trackId = row.libraryTrackId,
                                                spotifyUri = song.uri,
                                                artist = song.artists.firstOrNull(),
                                                spotifyAlbumId = a.id,
                                                spotifyArtistId = a.artistIds.firstOrNull()?.takeIf {
                                                    song.artists == a.artists
                                                }
                                            ),
                                            onPlayNext = queueSong?.let {
                                                { player.playNextSongs(listOf(it), origin) }
                                            },
                                            onAddToQueue = queueSong?.let {
                                                { player.addSongsToQueue(listOf(it), origin) }
                                            },
                                            addSongs = queueSong?.let { listOf(it) },
                                            showAlbum = false,
                                            onOpenInSpotify = { SpotifyUris.open(context, song.uri) },
                                            imageUrl = a.imageUrl,
                                            source = if (row.libraryTrackId ==
                                                null
                                            ) {
                                                Source.Spotify(pinned = false)
                                            } else {
                                                null
                                            }
                                        )
                                    }
                                }
                            ) {
                                TitleWithDot(
                                    row.song.song.title,
                                    inPlaylist =
                                        row.song.song.uri in listed.first || row.libraryTrackId in listed.second
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun albumFacts(album: SpotifyAlbumEntity): String {
    val type = when (album.albumType) {
        "single" -> stringResource(R.string.release_single)
        "compilation" -> stringResource(R.string.release_compilation)
        else -> stringResource(R.string.release_album)
    }
    val songs = pluralStringResource(R.plurals.library_songs, album.trackCount, album.trackCount)
    return listOfNotNull(album.year?.toString(), type, songs).joinToString(" · ")
}

class SpotifyArtistViewModel(application: Application, private val artistId: String) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    val artist: StateFlow<SpotifyArtistEntity?> =
        container.shelfDao.artist(artistId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val releases: StateFlow<List<SpotifyAlbumEntity>> =
        container.shelfDao.releases(artistId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _asked = MutableStateFlow<Asked>(Asked.Asking)
    val asked: StateFlow<Asked> = _asked.asStateFlow()

    /** *About* under the name: found through Wikidata by the Spotify ID. */
    val about = ArtistAboutState(viewModelScope, application as JewelcaseApplication, "spotify:$artistId") {
        // Asked for, not waited for: an artist not known yet may not come (offline).
        val name = container.shelves.artist(artistId).name
        AboutQuery(key = "spotify:$artistId", name = name, spotifyId = artistId)
    }

    val connected: StateFlow<Boolean> = container.spotifyAccount.state
        .map { it is SpotifyAccount.State.Connected }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** *Follow* (Jewelcase's): on Spotify, then here at once. */
    val following = SpotifyLibraryToggle(viewModelScope, application)

    /** The Popular section (Jewelcase's): their Spotify songs played most, and Deezer's. */
    val popular = PopularState(viewModelScope, application as JewelcaseApplication, null) {
        val name = artist.filterNotNull().first().name
        PopularSongs.spotifyArtist(artistId, name, asked.map { it !is Asked.Asking }) {
            container.shelfDao.releases(artistId).first()
        }
    }

    fun setFollowed(followed: Boolean, name: String) =
        following.set(followed, { container.shelves.setFollowed(artistId, it) }) {
            getApplication<Application>().getString(
                if (it) R.string.spotify_artist_followed else R.string.spotify_artist_unfollowed,
                name
            )
        }

    init {
        read()
        // Followed in the Spotify app since the last sync? Asked once while the app runs.
        viewModelScope.launch {
            try {
                container.shelves.artist(artistId)
            } catch (e: IOException) {
                return@launch
            }
            container.shelves.checkFollowed(artistId)
        }
    }

    /** The first page (when not read within a week), every release ([all]), or again ([force]). */
    fun read(all: Boolean = false, force: Boolean = false) {
        _asked.value = Asked.Asking
        viewModelScope.launch {
            _asked.value = try {
                // In the app's scope: Spotify's answer is kept even when the page closes first.
                container.scope.async { container.shelves.releases(artistId, all, force) }.await()
                Asked.Done
            } catch (e: IOException) {
                Asked.Failed(e.words(getApplication()))
            }
        }
    }
}

/**
 * A Spotify artist (CONCEPT.md §9.8, the owner's choice: as on the desktop): picture, genres,
 * Open in Spotify; their releases as Albums and EPs & Singles, the first 10 read when the page
 * opens (kept a week), *Show All Releases* for the rest, and when they were read with *Ask
 * Spotify Again*. No Play All: Spotify's top tracks are gone for apps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyArtistScreen(artistId: String, open: (PageKey) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel(key = "spotify-artist-$artistId") { SpotifyArtistViewModel(app, artistId) }
    val artist by viewModel.artist.collectAsStateWithLifecycle()
    val releases by viewModel.releases.collectAsStateWithLifecycle()
    val asked by viewModel.asked.collectAsStateWithLifecycle()
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val following by viewModel.following.busy.collectAsStateWithLifecycle()
    val popularPlayed by viewModel.popular.played.collectAsStateWithLifecycle()
    val popularDeezer by viewModel.popular.deezer.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val about by viewModel.about.about.collectAsStateWithLifecycle()
    val aboutAsk by viewModel.about.ask.collectAsStateWithLifecycle()
    var pulled by remember { mutableStateOf(false) }
    val asking = stillAsking(asked, aboutAsk)
    LaunchedEffect(asking) { if (!asking) pulled = false }

    val gridState = rememberLazyGridState()
    CoverPage(null, artist?.imageUrl) { sheen ->
        CoverPageLayout(gridState.canScrollBackward, bar = {
            TopAppBar(
                colors = sheenBarColors(),
                title = {},
                navigationIcon = {
                    IconButton(onClick = back) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    ItemMenu(
                        onPlayNext = null,
                        onAddToQueue = null,
                        onOpenInSpotify = { SpotifyUris.open(context, "spotify:artist:$artistId") }
                    )
                }
            )
        }) { top ->
            // Pulling the page down asks Spotify again, as *Ask Spotify Again* does.
            val refreshing = pulled && asking
            val pull = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = refreshing,
                state = pull,
                indicator = { CoverPageIndicator(pull, refreshing, top) },
                onRefresh = {
                    pulled = true
                    viewModel.read(force = true)
                    if (aboutOpen) viewModel.about.open(force = true)
                },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 140.dp),
                    state = gridState,
                    contentPadding = PaddingValues(start = 16.dp, top = top + 16.dp, end = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SheenHeader(sheen) {
                            ArtistHeader(
                                artist?.name.orEmpty(),
                                artist?.imageUrl,
                                artist?.genres?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                                pictureModifier = Modifier.sheenCover()
                            ) {
                                val a = artist
                                if (connected && a != null) {
                                    SpotifyLibraryButton(
                                        on = a.followedPosition != null,
                                        busy = following,
                                        artist = true,
                                        onChange = { viewModel.setFollowed(it, a.name) },
                                        modifier = Modifier.padding(top = 12.dp)
                                    )
                                }
                                ArtistAbout(about, aboutAsk, aboutOpen, onToggle = {
                                    aboutOpen = !aboutOpen
                                    if (aboutOpen) viewModel.about.open()
                                })
                            }
                        }
                    }
                    popularSection(
                        popularPlayed,
                        popularDeezer,
                        connected,
                        "spotify-artist:$artistId",
                        viewModel.popular::find
                    )
                    spotifyReleases(releases, artist, asked, open, onShowAll = { viewModel.read(all = true) }) {
                        viewModel.read(force = true)
                    }
                }
            }
        }
    }
}

/**
 * An artist's releases on Spotify as sections (Albums, EPs & Singles), with when they were read
 * and the buttons to read more or again; on Spotify artist pages, and on library artists' pages
 * under "On Spotify" ([inLibraryToo] off: the library's own are left out).
 */
fun LazyGridScope.spotifyReleases(
    releases: List<SpotifyAlbumEntity>,
    artist: SpotifyArtistEntity?,
    asked: Asked,
    open: (PageKey) -> Unit,
    inLibraryToo: Boolean = true,
    onShowAll: () -> Unit,
    onAskAgain: () -> Unit
) {
    val shown = if (inLibraryToo) releases else releases.filterNot { it.inLibrary }
    val (albums, singles) = shown.partition { it.albumType != "single" }
    item(span = { GridItemSpan(maxLineSpan) }) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            val read = artist?.releasesReadAt
            Text(
                when {
                    asked is Asked.Failed -> stringResource(R.string.spotify_page_failed, asked.reason)

                    read != null && System.currentTimeMillis() - read < DateUtils.MINUTE_IN_MILLIS ->
                        stringResource(R.string.spotify_read_now)

                    read != null -> stringResource(
                        R.string.spotify_read_ago,
                        DateUtils.getRelativeTimeSpanString(read).toString()
                    )

                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (asked is Asked.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f)
            )
            if (asked is Asked.Asking) {
                DelayedLoadingIndicator(Modifier.size(32.dp))
            } else {
                TextButton(onClick = onAskAgain) { Text(stringResource(R.string.spotify_ask_again)) }
            }
        }
    }
    section(R.string.artist_albums, albums, open)
    section(R.string.artist_eps_singles, singles, open)
    if (asked is Asked.Done && shown.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(
                    if (releases.isEmpty()) R.string.spotify_no_releases else R.string.spotify_all_in_library
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    val total = artist?.releasesTotal ?: 0
    if (total > releases.size && asked !is Asked.Asking) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            TextButton(onClick = onShowAll) {
                Text(pluralStringResource(R.plurals.spotify_show_all_releases, total, total))
            }
        }
    }
}

private fun LazyGridScope.section(title: Int, albums: List<SpotifyAlbumEntity>, open: (PageKey) -> Unit) {
    if (albums.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() }
        )
    }
    items(albums, key = { "release:${it.id}" }) { album ->
        AlbumTile(null, album.imageUrl, album.name, album.year?.toString().orEmpty()) {
            open(PageKey.SpotifyAlbumPage(album.id))
        }
    }
}

/** What asking Spotify for the page came to: still asking, or why it failed. */
@Composable
private fun AskedNote(asked: Asked) = when (asked) {
    Asked.Asking -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { DelayedLoadingIndicator() }
    is Asked.Failed -> Note(stringResource(R.string.spotify_page_failed, asked.reason))
    Asked.Done -> Unit
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
