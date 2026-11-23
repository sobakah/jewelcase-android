package io.github.sobakah.jewelcase.mobile.ui.search

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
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
import io.github.sobakah.jewelcase.mobile.library.db.AlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistRow
import io.github.sobakah.jewelcase.mobile.library.db.SongChoiceRow
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySearch
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumRow
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumTile
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistItem
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/** What a search shows (the chips under the field): everything, or one kind. */
enum class SearchFilter(@androidx.annotation.StringRes val label: Int) {
    All(R.string.search_filter_all),
    Songs(R.string.search_filter_songs),
    Albums(R.string.search_filter_albums),
    Artists(R.string.search_filter_artists),
    Spotify(R.string.search_filter_spotify);

    val songs get() = this == All || this == Songs
    val albums get() = this == All || this == Albums
    val artists get() = this == All || this == Artists
    val spotify get() = this == All || this == Spotify
}

/** Spotify's part of a search. */
sealed interface SpotifyResults {
    data object Idle : SpotifyResults

    data object NotConnected : SpotifyResults

    data object Loading : SpotifyResults

    data class Done(val results: List<SpotifySearch.Result>) : SpotifyResults

    data class Failed(val reason: String) : SpotifyResults
}

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    private val dao = container.library.dao

    val query = MutableStateFlow("")
    val filter = MutableStateFlow(SearchFilter.All)
    val recent: StateFlow<List<String>> =
        container.settings.recentSearches.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The query was used (a result opened or played, or Search pressed): a recent search. */
    fun used() {
        val q = query.value
        viewModelScope.launch { container.settings.rememberSearch(q) }
    }

    fun clearRecent() {
        viewModelScope.launch { container.settings.clearRecentSearches() }
    }
    private val trimmed = query.map { it.trim() }.distinctUntilChanged()

    val songs: StateFlow<List<SongChoiceRow>> = trimmed
        .flatMapLatest { if (it.isEmpty()) flowOf(emptyList()) else dao.searchTracks(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val albums: StateFlow<List<AlbumEntity>> = trimmed
        .flatMapLatest { if (it.isEmpty()) flowOf(emptyList()) else dao.searchAlbums(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val artists: StateFlow<List<ArtistRow>> = trimmed
        .flatMapLatest { if (it.isEmpty()) flowOf(emptyList()) else dao.searchArtists(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * Spotify is asked 450 ms after typing stops (Jewelcase's rule), each query once while the
     * app runs, and not while a filter leaves its songs out.
     */
    val spotify: StateFlow<SpotifyResults> =
        combine(trimmed, container.spotifyAccount.state, filter) { q, account, filter ->
            Triple(q, account is SpotifyAccount.State.Connected, filter.spotify)
        }
            .distinctUntilChanged()
            .transformLatest { (q, connected, wanted) ->
                when {
                    q.isEmpty() || !wanted -> emit(SpotifyResults.Idle)

                    !connected -> emit(SpotifyResults.NotConnected)

                    else -> {
                        delay(TYPING_PAUSE_MS)
                        emit(SpotifyResults.Loading)
                        emit(
                            try {
                                SpotifyResults.Done(container.spotifySearch.songs(q))
                            } catch (e: IOException) {
                                SpotifyResults.Failed(e.message ?: e.javaClass.simpleName)
                            }
                        )
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, SpotifyResults.Idle)

    private companion object {
        const val TYPING_PAUSE_MS = 450L
    }
}

/**
 * The Search tab (DESIGN.md §7.2): one field; the library's songs, albums and artists as you
 * type, then Spotify's songs, each marked by where it plays from. A Spotify song the matcher is
 * sure of plays from the file and isn't listed twice.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchScreen(open: (PageKey) -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel { SearchViewModel(app) }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val spotify by viewModel.spotify.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current

    Column(Modifier.fillMaxSize()) {
        Surface(
            shape = SearchBarDefaults.inputFieldShape,
            color = SearchBarDefaults.colors().containerColor,
            modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
        ) {
            SearchBarDefaults.InputField(
                query = query,
                onQueryChange = { viewModel.query.value = it },
                onSearch = {
                    focus.clearFocus()
                    viewModel.used()
                },
                expanded = false,
                onExpandedChange = {},
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { viewModel.query.value = "" }) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_clear))
                        }
                    }
                } else {
                    null
                }
            )
        }
        if (query.isBlank() && recent.isNotEmpty()) {
            RecentSearches(recent, onChoose = { viewModel.query.value = it }, onClear = viewModel::clearRecent)
            return@Column
        }
        if (query.isBlank()) {
            EmptyState(
                icon = painterResource(R.drawable.ic_search),
                title = stringResource(R.string.search_empty_title),
                body = stringResource(R.string.search_empty_body)
            )
            return@Column
        }
        // One kind of result, or all (a second tap on a chip shows all again).
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            SearchFilter.entries.forEach { chip ->
                FilterChip(
                    selected = filter == chip,
                    onClick = { viewModel.filter.value = if (filter == chip) SearchFilter.All else chip },
                    label = { Text(stringResource(chip.label)) }
                )
            }
        }
        val origin = "search"
        val openUsed: (PageKey) -> Unit = { page ->
            viewModel.used()
            open(page)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (filter.songs && songs.isNotEmpty()) {
                if (filter == SearchFilter.All) item { Heading(R.string.search_songs) }
                items(songs, key = { "song:${it.id}" }) { song ->
                    ResultRow(
                        title = song.title.orEmpty(),
                        details = listOfNotNull(song.artist, song.albumTitle).joinToString(" · "),
                        coverKey = song.coverKey,
                        imageUrl = null,
                        durationMs = song.durationMs,
                        stream = false,
                        onClick = {
                            viewModel.used()
                            player.play(listOf(song.id), origin = origin)
                        },
                        menu = {
                            SongMenu(
                                SongRef(song.title.orEmpty(), trackId = song.id, artist = song.artist),
                                onPlayNext = { player.playNext(listOf(song.id), origin) },
                                onAddToQueue = { player.addToQueue(listOf(song.id), origin) }
                            )
                        }
                    )
                }
            }
            if (filter == SearchFilter.Albums) {
                items(albums, key = { it.key }) { album ->
                    AlbumRow(
                        album.coverKey,
                        null,
                        album.title,
                        listOfNotNull(album.artistCredit, album.year?.toString()).joinToString(" · ")
                    ) {
                        openUsed(PageKey.AlbumPage(album.key))
                    }
                }
            } else if (filter.albums && albums.isNotEmpty()) {
                item { Heading(R.string.search_albums) }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(albums, key = { it.key }) { album ->
                            Box(Modifier.width(140.dp)) { AlbumTile(album, openUsed) }
                        }
                    }
                }
            }
            if (filter.artists && artists.isNotEmpty()) {
                if (filter == SearchFilter.All) item { Heading(R.string.search_artists) }
                items(artists, key = { "artist:${it.key}" }) { ArtistItem(it, openUsed) }
            }
            val nothing = (!filter.songs || songs.isEmpty()) && (!filter.albums || albums.isEmpty()) &&
                (!filter.artists || artists.isEmpty())
            if (filter != SearchFilter.Spotify && nothing) {
                item { Note(stringResource(R.string.search_nothing)) }
            }
            if (filter.spotify) item { Heading(R.string.search_on_spotify) }
            if (filter.spotify) {
                when (val s = spotify) {
                    SpotifyResults.Idle -> Unit

                    SpotifyResults.NotConnected -> item { Note(stringResource(R.string.search_spotify_not_connected)) }

                    SpotifyResults.Loading -> item {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            DelayedLoadingIndicator()
                        }
                    }

                    is SpotifyResults.Failed -> item { Note(stringResource(R.string.search_spotify_failed, s.reason)) }

                    is SpotifyResults.Done -> {
                        // A song the library has is listed once, among the library's (when they're shown).
                        val listed = if (filter.songs) songs.map { it.id }.toSet() else emptySet()
                        val results = s.results.filter { it.libraryTrackId == null || it.libraryTrackId !in listed }
                        if (results.isEmpty()) item { Note(stringResource(R.string.search_spotify_nothing)) }
                        items(results, key = { "spotify:${it.song.uri}" }) { result ->
                            val song = result.song
                            val queueSong: QueueSong? = when {
                                result.libraryTrackId != null -> QueueSong.Library(result.libraryTrackId)

                                song.isPlayable && !song.isLocal -> QueueSong.Stream(
                                    song.uri,
                                    song.title,
                                    song.artists,
                                    song.album,
                                    song.durationMs,
                                    song.imageUrl
                                )

                                else -> null
                            }
                            ResultRow(
                                title = song.title,
                                details = listOfNotNull(song.artists.joinToString(", ").ifEmpty { null }, song.album)
                                    .joinToString(" · "),
                                coverKey = null,
                                imageUrl = song.imageUrl,
                                durationMs = song.durationMs,
                                stream = result.libraryTrackId == null,
                                onClick = {
                                    queueSong?.let {
                                        viewModel.used()
                                        player.playSongs(listOf(it), origin = origin)
                                    }
                                },
                                menu = {
                                    SongMenu(
                                        SongRef(
                                            song.title,
                                            trackId = result.libraryTrackId,
                                            spotifyUri = song.uri,
                                            artist = song.artists.firstOrNull()
                                        ),
                                        onPlayNext = queueSong?.let { { player.playNextSongs(listOf(it), origin) } },
                                        onAddToQueue = queueSong?.let {
                                            { player.addSongsToQueue(listOf(it), origin) }
                                        },
                                        onOpenInSpotify = { SpotifyUris.open(context, song.uri) },
                                        addSongs = queueSong?.let { listOf(it) }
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
private fun Heading(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }
    )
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

/** A song found: cover, title, details, the source badge (Spotify only), length, ⋮; as the playlist page's rows. */
@Composable
private fun ResultRow(
    title: String,
    details: String,
    coverKey: String?,
    imageUrl: String?,
    durationMs: Long,
    stream: Boolean,
    onClick: () -> Unit,
    menu: @Composable () -> Unit
) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Cover(coverKey, RoundedCornerShape(8.dp), Modifier.size(44.dp), imageUrl = imageUrl) },
        supportingContent = { Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (stream) SourceBadge(Source.Spotify(pinned = false))
                Text(formatDuration(durationMs))
                menu()
            }
        }
    ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** An empty field: the last searches (Jewelcase's *Recent Searches*), tap to search again. */
@Composable
private fun RecentSearches(recent: List<String>, onChoose: (String) -> Unit, onClear: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)
            ) {
                Text(
                    stringResource(R.string.search_recent),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClear) { Text(stringResource(R.string.search_recent_clear)) }
            }
        }
        items(recent, key = { it }) { query ->
            ListItem(
                leadingContent = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                modifier = Modifier.clickable { onChoose(query) }
            ) { Text(query, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}
