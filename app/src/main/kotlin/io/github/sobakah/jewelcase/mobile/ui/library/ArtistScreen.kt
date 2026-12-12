package io.github.sobakah.jewelcase.mobile.ui.library

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import io.github.sobakah.jewelcase.mobile.library.AboutQuery
import io.github.sobakah.jewelcase.mobile.library.ArtistPictures
import io.github.sobakah.jewelcase.mobile.library.DeezerPick
import io.github.sobakah.jewelcase.mobile.library.PopularSongs
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAlbumRow
import io.github.sobakah.jewelcase.mobile.library.db.ArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.ArtistPictureEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.library.db.TrackRow
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAccount
import io.github.sobakah.jewelcase.mobile.ui.PageKey
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPage
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPageIndicator
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPageLayout
import io.github.sobakah.jewelcase.mobile.ui.components.SheenHeader
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.sheenBarColors
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.spotify.Asked
import io.github.sobakah.jewelcase.mobile.ui.spotify.SpotifyLibraryButton
import io.github.sobakah.jewelcase.mobile.ui.spotify.SpotifyLibraryToggle
import io.github.sobakah.jewelcase.mobile.ui.spotify.spotifyReleases
import io.github.sobakah.jewelcase.mobile.words
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ArtistViewModel(application: Application, private val key: String) : AndroidViewModel(application) {
    private val container = (application as JewelcaseApplication).container
    private val dao = container.library.dao
    val artist: StateFlow<ArtistEntity?> = dao.artist(key).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The followed Spotify artist of this name (the library's artists have no Spotify ID on the phone). */
    val followed: StateFlow<SpotifyArtistEntity?> = artist
        .flatMapLatest { a -> if (a == null) flowOf(null) else container.shelfDao.followedNamed(a.name) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val spotifyReleases: StateFlow<List<SpotifyAlbumEntity>> = followed
        .flatMapLatest { f -> if (f == null) flowOf(emptyList()) else container.shelfDao.releases(f.id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _asked = MutableStateFlow<Asked>(Asked.Asking)
    val asked: StateFlow<Asked> = _asked.asStateFlow()

    /**
     * The Spotify artist of this name *Follow* offers ([ShelfDao.knownNamed]: followed, else the
     * only one known); once shown, kept while the page is open, so an unfollow can be undone.
     */
    val spotifyArtist: StateFlow<SpotifyArtistEntity?> = artist
        .flatMapLatest { a ->
            if (a ==
                null
            ) {
                flowOf(null)
            } else {
                keepShown(container.shelfDao.knownNamed(a.name), container.shelfDao::artist)
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val connected: StateFlow<Boolean> = container.spotifyAccount.state
        .map { it is SpotifyAccount.State.Connected }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** *Follow* (Jewelcase's, for library artists whose Spotify artist is known). */
    val following = SpotifyLibraryToggle(viewModelScope, application)

    fun setFollowed(spotifyId: String, followed: Boolean, name: String) =
        following.set(followed, { container.shelves.setFollowed(spotifyId, it) }) {
            getApplication<Application>().getString(
                if (it) R.string.spotify_artist_followed else R.string.spotify_artist_unfollowed,
                name
            )
        }

    /** Their picture: chosen by hand, else a followed Spotify artist's, else Deezer's. */
    val picture: StateFlow<String?> = dao.artistPicture(key).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val pictureEntry: StateFlow<ArtistPictureEntity?> =
        dao.pictureEntry(key).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Where the picture shown is from, to say under it (Deezer's or Spotify's; a photo of one's own: nothing). */
    val pictureCredit: StateFlow<Int?> = combine(picture, pictureEntry) { url, entry ->
        if (url == null || url != entry?.url) {
            null
        } else {
            when (entry.source) {
                ArtistPictures.SOURCE -> R.string.artist_picture_deezer
                ArtistPictures.SPOTIFY -> R.string.artist_picture_from_spotify
                else -> null
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // Choosing the picture (ArtistPictureSheet) ------------------------------------------------

    /** Spotify artists of this name the app knows already (followed, opened, found): no request. */
    suspend fun knownSpotify(): List<SpotifyArtistEntity> {
        val name = artist.filterNotNull().first().name
        return container.shelfDao.allArtists().filter { it.name.equals(name, ignoreCase = true) && it.imageUrl != null }
    }

    /** One Spotify search for the name. Throws as SpotifyApi. */
    suspend fun findOnSpotify(): List<SpotifyArtistEntity> =
        container.shelves.artistsNamed(artist.filterNotNull().first().name).filter { it.imageUrl != null }

    /** Deezer's artists of the name (one request); `null` with Online off. Throws [java.io.IOException]. */
    suspend fun deezerCandidates(): List<DeezerPick.Artist>? =
        container.artistPictures.candidates(artist.filterNotNull().first())

    fun choose(url: String, source: String) {
        viewModelScope.launch {
            container.artistPictures.pin(key, url, source)
            container.ownArtistPictures.delete(key)
        }
    }

    /** A photo of one's own: copied into the app's storage first. */
    fun chooseOwn(photo: android.net.Uri, failed: (String) -> Unit) {
        viewModelScope.launch {
            try {
                container.artistPictures.pin(key, container.ownArtistPictures.save(key, photo), ArtistPictures.OWN)
            } catch (e: java.io.IOException) {
                failed(e.words(getApplication()))
            }
        }
    }

    /** Back to the automatic picture, looked up again. */
    fun automatic() {
        viewModelScope.launch {
            container.ownArtistPictures.delete(key)
            container.artistPictures.reset(artist.filterNotNull().first())
        }
    }

    /** *About* under the name: who they are by the tags' MusicBrainz IDs, their releases, a followed Spotify artist. */
    val about = ArtistAboutState(viewModelScope, application as JewelcaseApplication, "library:$key") {
        val name = artist.filterNotNull().first().name
        val songs = dao.artistMbids(key)
        // The ID beside the artist's name among an album's artists (or an album's only one).
        val mbid = songs.firstNotNullOfOrNull { song ->
            val at = song.albumArtists.indexOfFirst { it.equals(name, ignoreCase = true) }
            when {
                at >= 0 -> song.mbAlbumArtistIds.getOrNull(at)
                song.albumArtists.size <= 1 -> song.mbAlbumArtistIds.singleOrNull()
                else -> null
            }
        }
        AboutQuery(
            key = "library:$key",
            name = name,
            mbid = mbid,
            releaseIds = songs.mapNotNull { it.mbAlbumId }.distinct(),
            // Read here, not from [followed]: the page may have only just opened.
            spotifyId = container.shelfDao.followedNamed(name).first()?.id
        )
    }

    init {
        viewModelScope.launch { readFor(followed.filterNotNull().first().id, all = false, force = false) }
        // In the app's scope: what Deezer answers is kept even when the page closes first.
        viewModelScope.launch {
            val named = artist.filterNotNull().first()
            container.scope.launch { container.artistPictures.lookUp(named) }
        }
        // Followed in the Spotify app since the last sync? Asked once while the app runs.
        viewModelScope.launch {
            connected.first { it }
            container.shelves.checkFollowed(spotifyArtist.filterNotNull().first().id)
        }
    }

    /** "On Spotify": every release ([all]), or as many again ([force]). */
    fun read(all: Boolean = false, force: Boolean = false) {
        readFor(followed.value?.id ?: return, all, force)
    }

    /** The first page when the page opens (kept a week), or as [read] asks. */
    private fun readFor(id: String, all: Boolean, force: Boolean) {
        _asked.value = Asked.Asking
        viewModelScope.launch {
            _asked.value = try {
                // In the app's scope: Spotify's answer is kept even when the page closes first.
                container.scope.async { container.shelves.releases(id, all, force) }.await()
                Asked.Done
            } catch (e: java.io.IOException) {
                Asked.Failed(e.words(getApplication()))
            }
        }
    }
    val albums: StateFlow<List<ArtistAlbumRow>?> =
        dao.artistAlbums(key).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The Popular section: their Deezer artist kept under a followed Spotify artist's ID (else the
     * name), told apart by the library's album titles and the Spotify releases known.
     */
    val popular = PopularState(viewModelScope, application as JewelcaseApplication, key) {
        val name = artist.filterNotNull().first().name
        val spotifyId = container.shelfDao.followedNamed(name).first()?.id
        val releases = spotifyId?.let { container.shelfDao.releases(it).first() }.orEmpty()
        PopularSongs.Artist(
            PopularSongs.keyFor(spotifyId, name),
            name,
            dao.artistAlbumTitles(key) + releases.map { it.name },
            releases.mapNotNull { it.upc }
        )
    }
    val appearsOn: StateFlow<List<TrackRow>> =
        dao.artistAppearsOn(key).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
}

/**
 * A library artist (DESIGN.md §7.3): their albums, the joint ones, and their songs on other
 * artists' albums (Jewelcase's artist page: a member's solo song on the band's album).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ArtistScreen(key: String, open: (PageKey) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val viewModel = viewModel(key = key) { ArtistViewModel(app, key) }
    val artist by viewModel.artist.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val appearsOn by viewModel.appearsOn.collectAsStateWithLifecycle()
    val followed by viewModel.followed.collectAsStateWithLifecycle()
    val spotify by viewModel.spotifyReleases.collectAsStateWithLifecycle()
    val asked by viewModel.asked.collectAsStateWithLifecycle()
    val picture by viewModel.picture.collectAsStateWithLifecycle()
    val spotifyArtist by viewModel.spotifyArtist.collectAsStateWithLifecycle()
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val following by viewModel.following.busy.collectAsStateWithLifecycle()
    val credit by viewModel.pictureCredit.collectAsStateWithLifecycle()
    val popularPlayed by viewModel.popular.played.collectAsStateWithLifecycle()
    val popularDeezer by viewModel.popular.deezer.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val about by viewModel.about.about.collectAsStateWithLifecycle()
    val aboutAsk by viewModel.about.ask.collectAsStateWithLifecycle()
    val player = LocalPlayer.current
    val own = albums.orEmpty().filter { it.role == "credit" }
    val joint = albums.orEmpty().filter { it.role != "credit" }

    // Pulling the page down asks Spotify again (the owner), as *Ask Spotify Again* does, and
    // looks them up again when *About* is open.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(asked, aboutAsk) { if (asked !is Asked.Asking && aboutAsk != AboutAsk.Asking) pulled = false }

    val gridState = rememberLazyGridState()
    CoverPage(null, picture) { sheen ->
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
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.artist_picture_change)) },
                                onClick = {
                                    menu = false
                                    choosing = true
                                }
                            )
                        }
                    }
                }
            )
        }) { top ->
            if (choosing) ArtistPictureSheet(viewModel, onDismiss = { choosing = false })
            val refreshing = pulled && (asked is Asked.Asking || aboutAsk == AboutAsk.Asking)
            val pull = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = refreshing,
                state = pull,
                indicator = { CoverPageIndicator(pull, refreshing, top) },
                onRefresh = {
                    pulled = true
                    if (followed != null) viewModel.read(force = true)
                    if (aboutOpen) viewModel.about.open(force = true)
                },
                enabled = followed != null || aboutOpen,
                modifier = Modifier.fillMaxSize()
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 156.dp),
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
                                picture,
                                details = null,
                                credit = credit?.let { stringResource(it) },
                                onPictureClick = { choosing = true },
                                pictureModifier = Modifier.sheenCover()
                            ) {
                                val known = spotifyArtist
                                if (connected && known != null) {
                                    SpotifyLibraryButton(
                                        on = known.followedPosition != null,
                                        busy = following,
                                        artist = true,
                                        onChange = { viewModel.setFollowed(known.id, it, known.name) },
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
                    // Above the albums, as on the desktop.
                    popularSection(popularPlayed, popularDeezer, connected, "artist:$key", viewModel.popular::find)
                    albumSection(
                        R.string.artist_albums,
                        own,
                        open,
                        showHeader =
                            joint.isNotEmpty() || appearsOn.isNotEmpty() ||
                                popularPlayed.isNotEmpty() || popularDeezer.isNotEmpty()
                    )
                    albumSection(R.string.artist_collaborations, joint, open)
                    if (appearsOn.isNotEmpty()) {
                        header(R.string.artist_appears_on)
                        val ids = appearsOn.map { it.id }
                        val origin = "artist:$key"
                        itemsIndexed(appearsOn, key = { _, t ->
                            "t${t.id}"
                        }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { i, t ->
                            SwipeToQueue({ player.addToQueue(listOf(t.id), origin) }) {
                                ListItem(
                                    leadingContent = {
                                        Cover(t.coverKey, RoundedCornerShape(8.dp), Modifier.size(48.dp))
                                    },
                                    supportingContent = {
                                        Text(
                                            listOfNotNull(t.artist, t.albumTitle).joinToString(" · "),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(formatDuration(t.durationMs))
                                            SongMenu(
                                                SongRef(t.title.orEmpty(), trackId = t.id, artist = t.artist),
                                                onPlayNext = { player.playNext(listOf(t.id), origin) },
                                                onAddToQueue = { player.addToQueue(listOf(t.id), origin) },
                                                coverKey = t.coverKey
                                            )
                                        }
                                    },
                                    modifier = Modifier.clickable { player.play(ids, start = i, origin = origin) }
                                ) { Text(t.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                    // Releases on Spotify that aren't in the library (CONCEPT.md §9.8), for followed artists.
                    if (followed != null) {
                        header(R.string.artist_on_spotify)
                        spotifyReleases(
                            spotify,
                            followed,
                            asked,
                            open,
                            inLibraryToo = false,
                            onShowAll = { viewModel.read(all = true) },
                            onAskAgain = { viewModel.read(force = true) }
                        )
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.header(title: Int) {
    item(key = "h$title", span = { GridItemSpan(maxLineSpan) }) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() }
        )
    }
}

private fun LazyGridScope.albumSection(
    title: Int,
    albums: List<ArtistAlbumRow>,
    open: (PageKey) -> Unit,
    showHeader: Boolean = true
) {
    if (albums.isEmpty()) return
    if (showHeader) header(title)
    items(albums, key = { it.album.key }) { row -> AlbumTile(row.album, open) }
}

/**
 * [known] as it changes, except that once it named an artist, a later "none" keeps that one
 * ([byId]): unfollowed on the page while another of the name is known, the button stays.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun keepShown(
    known: Flow<SpotifyArtistEntity?>,
    byId: (String) -> Flow<SpotifyArtistEntity?>
): Flow<SpotifyArtistEntity?> {
    var shown: String? = null
    return known.flatMapLatest { now ->
        when {
            now != null -> flowOf(now).also { shown = now.id }
            else -> shown?.let(byId) ?: flowOf(null)
        }
    }
}
