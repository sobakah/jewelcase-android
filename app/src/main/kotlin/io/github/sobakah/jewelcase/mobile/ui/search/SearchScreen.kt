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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyArtist
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyKind
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySearch
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyUris
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.DelayedLoadingIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumRow
import io.github.sobakah.jewelcase.mobile.ui.library.AlbumTile
import io.github.sobakah.jewelcase.mobile.ui.library.ArtistItem
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.words
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/** What kind of results a search shows (the first chips under the field): all, or one kind. */
enum class SearchKind(@androidx.annotation.StringRes val label: Int?) {
    All(null),
    Songs(R.string.search_filter_songs),
    Albums(R.string.search_filter_albums),
    Artists(R.string.search_filter_artists);

    val songs get() = this == All || this == Songs
    val albums get() = this == All || this == Albums
    val artists get() = this == All || this == Artists

    /** What Spotify is asked for: one kind, or (All) every kind in one request. */
    val spotify: SpotifyKind?
        get() = when (this) {
            All -> null
            Songs -> SpotifyKind.Song
            Albums -> SpotifyKind.Album
            Artists -> SpotifyKind.Artist
        }
}

/**
 * Where a search's results come from (the last chips): both, only the library, or only
 * Spotify; it narrows whatever kind is chosen (the owner's wish).
 */
enum class SearchSource(@androidx.annotation.StringRes val label: Int?) {
    Everywhere(null),
    Library(R.string.search_filter_library),
    Spotify(R.string.search_filter_spotify);

    val library get() = this != Spotify
    val spotify get() = this != Library
}

/** Spotify's part of a search. */
sealed interface SpotifyResults {
    data object Idle : SpotifyResults

    data object NotConnected : SpotifyResults

    data object Loading : SpotifyResults

    /** [readingMore]: *More From Spotify* is asking; [moreFailed]: why it couldn't. */
    data class Done(val found: SpotifySearch.Found, val readingMore: Boolean = false, val moreFailed: String? = null) :
        SpotifyResults

    data class Failed(val reason: String) : SpotifyResults
}

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    private val dao = container.library.dao

    val query = MutableStateFlow("")
    val kind = MutableStateFlow(SearchKind.All)
    val source = MutableStateFlow(SearchSource.Everywhere)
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
     * app runs, and not while only the library is shown: every kind in one request, or only the
     * kind chosen before searching (the owner, 2026-11-25). A chip chosen afterwards narrows what
     * is there without asking again (`SpotifySearch`).
     */
    private val _spotify = MutableStateFlow<SpotifyResults>(SpotifyResults.Idle)
    val spotify: StateFlow<SpotifyResults> = _spotify.asStateFlow()

    init {
        var lastQuery = ""
        viewModelScope.launch {
            combine(trimmed, container.spotifyAccount.state, source, kind) { q, account, source, kind ->
                SpotifyAsk(q, account is SpotifyAccount.State.Connected, source.spotify, kind.spotify)
            }
                .distinctUntilChanged()
                .collectLatest { ask ->
                    when {
                        ask.query.isEmpty() || !ask.wanted -> _spotify.value = SpotifyResults.Idle

                        !ask.connected -> _spotify.value = SpotifyResults.NotConnected

                        else -> {
                            // Only typing waits; a chip changed keeps what's shown until the answer.
                            val typed = ask.query != lastQuery
                            if (typed) delay(TYPING_PAUSE_MS)
                            lastQuery = ask.query
                            if (typed || _spotify.value !is SpotifyResults.Done) _spotify.value = SpotifyResults.Loading
                            _spotify.value = try {
                                SpotifyResults.Done(container.spotifySearch.search(ask.query, ask.kind))
                            } catch (e: IOException) {
                                SpotifyResults.Failed(e.words(getApplication()))
                            }
                        }
                    }
                }
        }
    }

    private data class SpotifyAsk(
        val query: String,
        val connected: Boolean,
        val wanted: Boolean,
        val kind: SpotifyKind?
    )

    /** *More From Spotify*: the next 10 of the kind chosen (one request). */
    fun more() {
        val shown = _spotify.value as? SpotifyResults.Done ?: return
        val kind = kind.value.spotify ?: return
        if (shown.readingMore) return
        val q = query.value.trim()
        _spotify.value = shown.copy(readingMore = true, moreFailed = null)
        viewModelScope.launch {
            _spotify.value = try {
                SpotifyResults.Done(container.spotifySearch.more(q, kind))
            } catch (e: IOException) {
                shown.copy(moreFailed = e.words(getApplication()))
            }
        }
    }

    /** A Spotify artist found: kept as a known one, then its page opens (asking nothing more). */
    fun openArtist(artist: SpotifyArtist, open: () -> Unit) {
        viewModelScope.launch {
            container.shelves.remember(artist)
            open()
        }
    }

    private companion object {
        const val TYPING_PAUSE_MS = 450L
    }
}

/**
 * The Search tab (DESIGN.md §7.2): one field; the library's songs, albums and artists as you
 * type, then Spotify's songs, albums and artists, each marked by where it plays from. What the
 * library has (a song the matcher is sure of, the same release, an artist of that name) opens
 * the library's and isn't listed twice. The chips narrow it by kind and by source.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchScreen(open: (PageKey) -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel { SearchViewModel(app) }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val kind by viewModel.kind.collectAsStateWithLifecycle()
    val source by viewModel.source.collectAsStateWithLifecycle()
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
                placeholder = { Text(searchHint(kind, source), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
        // One kind of result, or all, and from where (a second tap on a chip lets go of it); also
        // before searching (the owner: Spotify is then asked for that kind alone).
        FilterChips(
            kind,
            source,
            onKind = { viewModel.kind.value = if (kind == it) SearchKind.All else it },
            onSource = { viewModel.source.value = if (source == it) SearchSource.Everywhere else it }
        )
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
        val origin = "search"
        val openUsed: (PageKey) -> Unit = { page ->
            viewModel.used()
            open(page)
        }
        val inLibrary = source.library
        LazyColumn(Modifier.fillMaxSize()) {
            if (inLibrary && kind.songs && songs.isNotEmpty()) {
                if (kind == SearchKind.All) item { Heading(R.string.search_songs) }
                items(songs, key = { "song:${it.id}" }) { song ->
                    SwipeToQueue({ player.addToQueue(listOf(song.id), origin) }) {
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
                                    onAddToQueue = { player.addToQueue(listOf(song.id), origin) },
                                    coverKey = song.coverKey
                                )
                            }
                        )
                    }
                }
            }
            if (inLibrary && kind.albums && albums.isNotEmpty()) {
                if (kind == SearchKind.All) item { Heading(R.string.search_albums) }
                albumResults(
                    albums.map { album ->
                        AlbumFound(
                            "album:${album.key}",
                            album.coverKey,
                            null,
                            album.title,
                            album.artistCredit,
                            album.year
                        ) { openUsed(PageKey.AlbumPage(album.key)) }
                    },
                    asRow = kind == SearchKind.All
                )
            }
            if (inLibrary && kind.artists && artists.isNotEmpty()) {
                if (kind == SearchKind.All) item { Heading(R.string.search_artists) }
                items(artists, key = { "artist:${it.key}" }) { ArtistItem(it, openUsed) }
            }
            val nothing = (!kind.songs || songs.isEmpty()) && (!kind.albums || albums.isEmpty()) &&
                (!kind.artists || artists.isEmpty())
            if (inLibrary && nothing) {
                item { Note(stringResource(R.string.search_nothing)) }
            }
            if (source.spotify) item { Heading(R.string.search_on_spotify) }
            if (source.spotify) {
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
                        // What the library has is listed once, among the library's (when they're shown).
                        val listedSongs = if (inLibrary && kind.songs) songs.map { it.id }.toSet() else emptySet()
                        val listedAlbums = if (inLibrary && kind.albums) albums.map { it.key }.toSet() else emptySet()
                        val listedArtists = if (inLibrary &&
                            kind.artists
                        ) {
                            artists.map { it.key }.toSet()
                        } else {
                            emptySet()
                        }
                        val results = if (!kind.songs) {
                            emptyList()
                        } else {
                            s.found.songs.filter { it.libraryTrackId == null || it.libraryTrackId !in listedSongs }
                        }
                        val foundAlbums = if (!kind.albums) {
                            emptyList()
                        } else {
                            s.found.albums.filter { it.libraryAlbumKey == null || it.libraryAlbumKey !in listedAlbums }
                        }
                        val foundArtists = if (!kind.artists) {
                            emptyList()
                        } else {
                            s.found.artists.filter {
                                it.libraryArtistKey == null || it.libraryArtistKey !in listedArtists
                            }
                        }
                        if (results.isEmpty() && foundAlbums.isEmpty() && foundArtists.isEmpty()) {
                            item { Note(stringResource(R.string.search_spotify_nothing)) }
                        }
                        // One kind shown: Spotify's next 10 of it, on request.
                        val moreOf = kind.spotify?.takeIf { it in s.found.more }
                        val moreRow: LazyListScope.() -> Unit = {
                            if (moreOf != null) {
                                item(key = "spotify-more") {
                                    MoreFromSpotify(s.readingMore, s.moreFailed, viewModel::more)
                                }
                            }
                        }
                        val headed = kind == SearchKind.All
                        if (results.isNotEmpty() && headed) item { SubHeading(R.string.search_songs) }
                        items(results, key = { "spotify:${it.song.uri}" }) { result ->
                            SpotifySongRow(result, origin, onUsed = viewModel::used)
                        }
                        if (foundAlbums.isNotEmpty()) {
                            if (headed) item { SubHeading(R.string.search_albums) }
                            albumResults(
                                foundAlbums.map { found ->
                                    val album = found.album
                                    AlbumFound(
                                        "spotify-album:${album.id}",
                                        null,
                                        album.imageUrl,
                                        album.name,
                                        album.artists.joinToString(", "),
                                        album.year
                                    ) {
                                        openUsed(
                                            found.libraryAlbumKey?.let(PageKey::AlbumPage)
                                                ?: PageKey.SpotifyAlbumPage(album.id)
                                        )
                                    }
                                },
                                asRow = headed
                            )
                        }
                        if (foundArtists.isNotEmpty()) {
                            if (headed) item { SubHeading(R.string.search_artists) }
                            items(foundArtists, key = { "spotify-artist:${it.artist.id}" }) { found ->
                                val artist = found.artist
                                ArtistItem(
                                    artist.name,
                                    artist.genres.take(2).joinToString(", ").ifEmpty { null },
                                    artist.imageUrl
                                ) {
                                    val key = found.libraryArtistKey
                                    if (key != null) {
                                        openUsed(PageKey.ArtistPage(key))
                                    } else {
                                        viewModel.openArtist(artist) { openUsed(PageKey.SpotifyArtistPage(artist.id)) }
                                    }
                                }
                            }
                        }
                        moreRow()
                    }
                }
            }
        }
    }
}

/**
 * The filters, in one row: the kinds, then (after a line) the sources. One of each is chosen at
 * most; none chosen shows everything.
 */
@Composable
private fun FilterChips(
    kind: SearchKind,
    source: SearchSource,
    onKind: (SearchKind) -> Unit,
    onSource: (SearchSource) -> Unit
) {
    val kindLabel = stringResource(R.string.search_filter_kind)
    val sourceLabel = stringResource(R.string.search_filter_source)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.semantics { contentDescription = kindLabel }
        ) {
            SearchKind.entries.forEach { chip ->
                val label = chip.label ?: return@forEach
                FilterChip(
                    selected = kind == chip,
                    onClick = { onKind(chip) },
                    label = { Text(stringResource(label)) }
                )
            }
        }
        VerticalDivider(Modifier.height(24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.semantics { contentDescription = sourceLabel }
        ) {
            SearchSource.entries.forEach { chip ->
                val label = chip.label ?: return@forEach
                FilterChip(
                    selected = source == chip,
                    onClick = { onSource(chip) },
                    label = { Text(stringResource(label)) },
                    leadingIcon = if (chip == SearchSource.Spotify) {
                        { SourceBadge(Source.Spotify(pinned = false), Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

/** An album found, the library's or Spotify's, as the search lists it. */
private class AlbumFound(
    val key: String,
    val coverKey: String?,
    val imageUrl: String?,
    val title: String,
    val artist: String?,
    val year: Int?,
    val onClick: () -> Unit
)

/** Albums found: tiles in a row among the other kinds ([asRow]), else one row each. */
private fun LazyListScope.albumResults(albums: List<AlbumFound>, asRow: Boolean) {
    if (asRow) {
        item(key = albums.first().key + ":row") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(albums, key = { it.key }) { album ->
                    Box(Modifier.width(140.dp)) {
                        AlbumTile(album.coverKey, album.imageUrl, album.title, album.artist.orEmpty(), album.onClick)
                    }
                }
            }
        }
    } else {
        items(albums, key = { it.key }) { album ->
            AlbumRow(
                album.coverKey,
                album.imageUrl,
                album.title,
                listOfNotNull(album.artist, album.year?.toString()).joinToString(" · "),
                album.onClick
            )
        }
    }
}

/** A song Spotify found: plays from the library's file when the matcher is sure of one. */
@Composable
private fun SpotifySongRow(result: SpotifySearch.Result, origin: String, onUsed: () -> Unit) {
    val player = LocalPlayer.current
    val context = LocalContext.current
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
    SwipeToQueue(queueSong?.let { q -> { player.addSongsToQueue(listOf(q), origin) } }) {
        ResultRow(
            title = song.title,
            details = listOfNotNull(song.artists.joinToString(", ").ifEmpty { null }, song.album).joinToString(" · "),
            coverKey = null,
            imageUrl = song.imageUrl,
            durationMs = song.durationMs,
            stream = result.libraryTrackId == null,
            onClick = {
                queueSong?.let {
                    onUsed()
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
                    onAddToQueue = queueSong?.let { { player.addSongsToQueue(listOf(it), origin) } },
                    onOpenInSpotify = { SpotifyUris.open(context, song.uri) },
                    addSongs = queueSong?.let { listOf(it) },
                    imageUrl = song.imageUrl,
                    source = if (result.libraryTrackId == null) Source.Spotify(pinned = false) else null
                )
            }
        )
    }
}

@Composable
private fun SubHeading(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp).semantics { heading() }
    )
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

/** *More From Spotify* below one kind's results: the next 10 (one request). */
@Composable
private fun MoreFromSpotify(reading: Boolean, failed: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (reading) {
            DelayedLoadingIndicator()
        } else {
            FilledTonalButton(onClick = onClick) { Text(stringResource(R.string.search_spotify_more)) }
        }
        failed?.let { Note(stringResource(R.string.search_spotify_failed, it)) }
    }
}

/** The field's hint: what the chips chose ("Search Albums on Spotify"), or everything everywhere. */
@Composable
private fun searchHint(kind: SearchKind, source: SearchSource): String {
    if (kind == SearchKind.All && source == SearchSource.Everywhere) return stringResource(R.string.search_hint)
    val what = stringResource(kind.label ?: R.string.search_hint_everything)
    return when (source) {
        // Short enough for the field: "Search Albums".
        SearchSource.Everywhere -> stringResource(R.string.search_hint_kind, what)

        SearchSource.Library -> stringResource(
            R.string.search_hint_chosen,
            what,
            stringResource(R.string.search_hint_library)
        )

        SearchSource.Spotify -> stringResource(
            R.string.search_hint_chosen,
            what,
            stringResource(R.string.search_hint_spotify)
        )
    }
}
