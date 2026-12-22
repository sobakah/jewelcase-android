package io.github.sobakah.jewelcase.mobile.ui.library

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.DeezerSong
import io.github.sobakah.jewelcase.mobile.library.PopularSongs
import io.github.sobakah.jewelcase.mobile.library.db.MostPlayedRow
import io.github.sobakah.jewelcase.mobile.library.db.loggedArtists
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.matching.remoteSong
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.settings.PopularMode
import io.github.sobakah.jewelcase.mobile.settings.PopularTap
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.ConnectedChoice
import io.github.sobakah.jewelcase.mobile.ui.components.ItemMenu
import io.github.sobakah.jewelcase.mobile.ui.components.PageHeading
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.components.rowHeight
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.words
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * An artist page's Popular section (Jewelcase's, CONCEPT.md §4.2), as Settings → *Popular Songs*
 * has it (off by default): *Your Most Played*, the artist's songs from the play log; and with
 * *Yours and Deezer's* and *Online* on, *Popular on Deezer* ([PopularSongs]), the only part for
 * an artist not played yet. Deezer's songs play from the library when it has them surely; the
 * others are found on Spotify when played.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PopularState(
    private val scope: CoroutineScope,
    private val app: JewelcaseApplication,
    /** The library artist's key; null on a Spotify artist's page (Spotify songs by name only). */
    libraryKey: String?,
    /** The page's artist, read when the section needs it. */
    private val artist: suspend () -> PopularSongs.Artist
) : PopularActions {
    /** A Deezer song: the library's copy if it surely has it, else (once found) its Spotify song. */
    data class DeezerEntry(
        val song: DeezerSong,
        val libraryTrackId: Long?,
        val stream: QueueSong.Stream?,
        /** The library file's cover, for a song the library has. */
        val coverKey: String? = null
    ) {
        val known: QueueSong? get() = libraryTrackId?.let(QueueSong::Library) ?: stream
    }

    private val container = app.container
    private val mode = container.settings.popularSongs.distinctUntilChanged()

    private val played: StateFlow<List<MostPlayedRow>> = mode
        .flatMapLatest { mode ->
            if (mode == PopularMode.Off) {
                flowOf(emptyList())
            } else {
                flow { emitAll(container.statsDao.artistMostPlayed(libraryKey, artist().name, PopularSongs.MOST)) }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val deezer = MutableStateFlow<List<DeezerEntry>>(emptyList())
    private val expanded = MutableStateFlow(false)

    val lists: StateFlow<PopularLists> = combine(played, deezer, expanded, ::PopularLists)
        .stateIn(scope, SharingStarted.Eagerly, PopularLists())

    override val keepsQueue: StateFlow<Boolean> = container.settings.popularTap
        .map { it == PopularTap.KeepQueue }
        .stateIn(scope, SharingStarted.Eagerly, true)

    override fun expand(on: Boolean) {
        expanded.value = on
    }

    init {
        // Songs played on another device come without an image: found, the list shows it.
        scope.launch {
            lists.map { it.playedShown }.distinctUntilChanged().collect { rows ->
                container.playPictures.songs(
                    rows.filter { it.coverKey == null && it.imageUrl == null }.mapNotNull { it.spotifyUri }
                )
            }
        }
        scope.launch {
            combine(mode, container.settings.onlineLookups) { mode, online ->
                mode == PopularMode.WithDeezer &&
                    online == true
            }
                .distinctUntilChanged()
                .collectLatest { on -> deezer.value = if (on) readDeezer() else emptyList() }
        }
    }

    /** Deezer's list with the library's copies and the songs found on Spotify before; none when Deezer can't be asked. */
    private suspend fun readDeezer(): List<DeezerEntry> {
        val songs = try {
            // In the app's scope: Deezer's answer is kept even when the page closes first.
            container.scope.async { container.popularSongs.deezerTop(artist()) }.await()
        } catch (e: IOException) {
            Log.i("JcPopular", "Deezer's popular songs couldn't be read: ${e.message}")
            return emptyList()
        }
        val ids = container.matcher.findSure(
            songs.map { remoteSong(it.title, listOf(it.artist), it.album, it.durationMs, null) }
        )
        val found = container.popularSongs.foundBefore(songs)
        val covers = container.library.dao.tracksById(ids.filterNotNull()).associate { it.id to it.coverKey }
        return songs.zip(ids) { song, id -> DeezerEntry(song, id, found[song.id], id?.let(covers::get)) }
    }

    /** Being looked for on Spotify, by Deezer's ID: another tap meanwhile asks nothing more. */
    private val looking = HashSet<Long>()

    override fun find(entry: DeezerEntry, then: (QueueSong) -> Unit) {
        entry.known?.let { return then(it) }
        if (!looking.add(entry.song.id)) return
        scope.launch {
            val stream = try {
                findKept(entry)
            } catch (e: IOException) {
                toast(app.getString(R.string.popular_find_failed, e.words(app)))
                return@launch
            }
            if (stream == null) {
                toast(app.getString(R.string.popular_not_found, entry.song.title))
                return@launch
            }
            then(stream)
        }.invokeOnCompletion { looking -= entry.song.id }
    }

    override fun findEach(entries: List<DeezerEntry>): Flow<QueueSong> = found(entries) { entry ->
        try {
            findKept(entry)
        } catch (e: IOException) {
            Log.i("JcPopular", "popular songs can't be looked for on Spotify now: ${e.message}")
            throw e
        }
    }

    /** [entry] on Spotify; found, the list has it. In the app's scope: it's kept even when the page closes first. */
    private suspend fun findKept(entry: DeezerEntry): QueueSong.Stream? {
        val stream = container.scope.async { container.popularSongs.findOnSpotify(entry.song) }.await() ?: return null
        deezer.value = deezer.value.map { if (it.song.id == entry.song.id) it.copy(stream = stream) else it }
        return stream
    }

    private fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
}

/** The section's two lists, and whether they're shown whole (*Show More*). */
data class PopularLists(
    val played: List<MostPlayedRow> = emptyList(),
    val deezer: List<PopularState.DeezerEntry> = emptyList(),
    val expanded: Boolean = false
) {
    val isEmpty get() = played.isEmpty() && deezer.isEmpty()
    val playedShown get() = shown(played)
    val deezerShown get() = shown(deezer)

    private fun <T> shown(list: List<T>) = if (expanded) list else list.take(PopularSongs.SHOWN)
}

/** What the section's rows do ([PopularState]). */
interface PopularActions {
    /** A song tapped plays in the current one's place; else the list shown becomes the queue. */
    val keepsQueue: StateFlow<Boolean>

    fun expand(on: Boolean)

    /** [entry]'s song, found on Spotify first if need be (a toast when it isn't), then [then]. */
    fun find(entry: PopularState.DeezerEntry, then: (QueueSong) -> Unit)

    /** The songs of [entries] one after another, each found when it's asked for; those not found are left out. */
    fun findEach(entries: List<PopularState.DeezerEntry>): Flow<QueueSong>
}

/**
 * The songs of [entries] one after another, those not known looked for with [find]. Once Spotify
 * can't be asked (offline, a wait), only those known follow: the others would ask in vain.
 */
internal fun found(
    entries: List<PopularState.DeezerEntry>,
    find: suspend (PopularState.DeezerEntry) -> QueueSong?
): Flow<QueueSong> = flow {
    var asks = true
    for (entry in entries) {
        val song = entry.known ?: try {
            if (asks) find(entry) else null
        } catch (_: IOException) {
            asks = false
            null
        }
        song?.let { emit(it) }
    }
}

/** A song from the play log, to play again. */
private fun MostPlayedRow.queueSong(): QueueSong? = when {
    trackId != null -> QueueSong.Library(trackId)

    spotifyUri != null -> QueueSong.Stream(
        spotifyUri,
        title,
        loggedArtists(artist, albumArtist),
        album,
        durationMs,
        imageUrl
    )

    else -> null
}

/**
 * The section, after the page's head: nothing when both lists are empty. With both, the two
 * side by side as pages (the owner, 2026-12-11): *Your Most Played* first, a flick or the
 * buttons above for *Popular on Deezer* and back, in compact rows (no swipe to the queue there:
 * a sideways swipe turns the page). One list alone shows as before, without buttons. Each list
 * shows five songs until *Show More*. A tap plays the song in the current one's place, or the
 * list shown from there ([PopularActions.keepsQueue]). [connected]: Spotify is connected
 * (Deezer's songs not in the library can't play without).
 */
fun LazyGridScope.popularSection(lists: PopularLists, connected: Boolean, origin: String, actions: PopularActions) {
    if (lists.isEmpty) return
    val played = lists.playedShown
    val deezer = lists.deezerShown
    item(key = "popular", span = { GridItemSpan(maxLineSpan) }) {
        PageHeading(R.string.popular_title)
    }
    if (played.isNotEmpty() && deezer.isNotEmpty()) {
        item(key = "popular-pages", span = { GridItemSpan(maxLineSpan) }) {
            PopularPages(lists, connected, origin, actions)
        }
        return
    }
    if (played.isNotEmpty()) {
        subheading("popular-played", R.string.popular_played)
        itemsIndexed(
            played,
            key = { _, row -> "popular-played:${row.trackId ?: row.spotifyUri}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) }
        ) { i, _ -> PlayedRow(played, i, origin, actions, swipe = true) }
    } else {
        subheading("popular-deezer", R.string.popular_deezer)
        itemsIndexed(
            deezer,
            key = { _, entry -> "popular-deezer:${entry.song.id}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) }
        ) { i, _ -> DeezerRow(deezer, i, connected, origin, actions, swipe = true) }
    }
    if (maxOf(lists.played.size, lists.deezer.size) > PopularSongs.SHOWN) {
        item(key = "popular-more", span = { GridItemSpan(maxLineSpan) }) { ShowMore(lists.expanded, actions::expand) }
    }
}

/** Under a list with more songs than shown. */
@Composable
private fun ShowMore(expanded: Boolean, onExpand: (Boolean) -> Unit) = Box(Modifier.height(ShowMoreHeight)) {
    TextButton(onClick = { onExpand(!expanded) }) {
        Text(stringResource(if (expanded) R.string.popular_show_less else R.string.popular_show_more))
    }
}

private val ShowMoreHeight = 48.dp

/**
 * Both lists as two pages under a connected button group. The pages are as high as the
 * current page's list, changing with the flick, so a short list leaves no gap below it.
 */
@Composable
private fun PopularPages(lists: PopularLists, connected: Boolean, origin: String, actions: PopularActions) {
    val played = lists.playedShown
    val deezer = lists.deezerShown
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val more = listOf(lists.played.size, lists.deezer.size).map { it > PopularSongs.SHOWN }
    val rowHeight = popularRowHeight()
    val heights = listOf(played.size, deezer.size)
        .mapIndexed { page, rows -> rowHeight * rows + if (more[page]) ShowMoreHeight else 0.dp }
    Column(Modifier.testTag("popular-pages")) {
        ConnectedChoice(
            listOf(R.string.popular_played, R.string.popular_deezer),
            pager.targetPage,
            onSelect = { scope.launch { pager.animateScrollToPage(it) } },
            modifier = Modifier.padding(vertical = 4.dp)
        )
        HorizontalPager(
            pager,
            verticalAlignment = Alignment.Top,
            key = { it },
            modifier = Modifier.clipToBounds().layout { measurable, constraints ->
                // Measured as high as the longer list, shown as high as where the flick is.
                val full = heights.max().roundToPx()
                val placeable = measurable.measure(constraints.copy(minHeight = full, maxHeight = full))
                val position = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                val height = lerp(heights[0], heights[1], position)
                layout(placeable.width, height.roundToPx()) { placeable.place(0, 0) }
            }
        ) { page ->
            Column {
                if (page == 0) {
                    played.indices.forEach { i -> PlayedRow(played, i, origin, actions, swipe = false) }
                } else {
                    deezer.indices.forEach { i -> DeezerRow(deezer, i, connected, origin, actions, swipe = false) }
                }
                if (more[page]) ShowMore(lists.expanded, actions::expand)
            }
        }
    }
}

/** [played]'s song [i]; a tap plays it, or them from there. */
@Composable
private fun PlayedRow(played: List<MostPlayedRow>, i: Int, origin: String, actions: PopularActions, swipe: Boolean) {
    val row = played[i]
    val player = LocalPlayer.current
    val song = row.queueSong()
    SwipeToQueue(song?.takeIf { swipe }?.let { s -> { player.addSongsToQueue(listOf(s), origin) } }) {
        PopularRow(
            title = row.title,
            details = row.album,
            coverKey = row.coverKey,
            imageUrl = row.imageUrl,
            stream = row.trackId == null,
            end = pluralStringResource(R.plurals.popular_plays, row.plays, row.plays),
            onClick = song?.let {
                {
                    if (actions.keepsQueue.value) {
                        player.playInstead(song, origin)
                    } else {
                        val before = played.take(i).mapNotNull { it.queueSong() }
                        player.playSongs(before + played.drop(i).mapNotNull { it.queueSong() }, before.size, origin)
                    }
                }
            }
        ) {
            SongMenu(
                SongRef(row.title, trackId = row.trackId, spotifyUri = row.spotifyUri, artist = row.artist),
                onPlayNext = song?.let { s -> { player.playNextSongs(listOf(s), origin) } },
                onAddToQueue = song?.let { s -> { player.addSongsToQueue(listOf(s), origin) } },
                addSongs = song?.let(::listOf),
                coverKey = row.coverKey,
                imageUrl = row.imageUrl,
                source = if (row.trackId == null) Source.Spotify(pinned = false) else null
            )
        }
    }
}

/**
 * [entries]' song [i]; a tap plays it (found on Spotify first if need be), or them from there:
 * those after it follow as they are found, those before it only if they need no finding.
 */
@Composable
private fun DeezerRow(
    entries: List<PopularState.DeezerEntry>,
    i: Int,
    connected: Boolean,
    origin: String,
    actions: PopularActions,
    swipe: Boolean
) {
    val entry = entries[i]
    val player = LocalPlayer.current
    val songActions = LocalSongActions.current
    val song = entry.song
    fun playable(entry: PopularState.DeezerEntry) = entry.known != null || connected
    val playable = playable(entry)
    SwipeToQueue(
        if (playable && swipe) {
            { actions.find(entry) { player.addSongsToQueue(listOf(it), origin) } }
        } else {
            null
        }
    ) {
        PopularRow(
            title = song.title,
            details = if (playable) song.album else stringResource(R.string.popular_not_playable),
            coverKey = entry.coverKey,
            imageUrl = if (entry.coverKey == null) song.coverUrl else null,
            stream = entry.libraryTrackId == null && playable,
            end = formatDuration(song.durationMs),
            onClick = if (playable) {
                {
                    actions.find(entry) { found ->
                        if (actions.keepsQueue.value) {
                            player.playInstead(found, origin)
                        } else {
                            val before = entries.take(i).mapNotNull { it.known }
                            val after = entries.drop(i + 1).filter(::playable)
                            player.playSongs(before + found, before.size, origin, more = actions.findEach(after))
                        }
                    }
                }
            } else {
                null
            }
        ) {
            val known = entry.known
            when {
                known != null -> SongMenu(
                    SongRef(
                        (known as? QueueSong.Stream)?.title ?: song.title,
                        trackId = entry.libraryTrackId,
                        spotifyUri = entry.stream?.uri,
                        artist = song.artist
                    ),
                    onPlayNext = { player.playNextSongs(listOf(known), origin) },
                    onAddToQueue = { player.addSongsToQueue(listOf(known), origin) },
                    addSongs = listOf(known),
                    coverKey = entry.coverKey,
                    imageUrl = entry.stream?.imageUrl ?: song.coverUrl.takeIf { entry.coverKey == null },
                    source = if (entry.libraryTrackId == null) Source.Spotify(pinned = false) else null
                )

                // Not found on Spotify yet: what finds it first (Jewelcase's).
                playable -> ItemMenu(
                    onPlayNext = { actions.find(entry) { player.playNextSongs(listOf(it), origin) } },
                    onAddToQueue = { actions.find(entry) { player.addSongsToQueue(listOf(it), origin) } },
                    onAddToPlaylist = songActions?.let { a -> { actions.find(entry) { a.addToPlaylist(listOf(it)) } } }
                )
            }
        }
    }
}

private fun LazyGridScope.subheading(key: String, title: Int) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )
    }
}

/** A Popular row's height: compact, so five fit where three list items did. */
@Composable
private fun popularRowHeight() =
    rowHeight(56.dp, MaterialTheme.typography.bodyLarge, MaterialTheme.typography.bodySmall)

/** A song: cover, title, its album (or why it can't play), the source badge (Spotify only), [end], ⋮. */
@Composable
private fun PopularRow(
    title: String,
    details: String?,
    coverKey: String?,
    imageUrl: String?,
    stream: Boolean,
    end: String,
    onClick: (() -> Unit)?,
    menu: @Composable () -> Unit
) {
    // A surface, as ListItem's: opaque over the swipe's background, the theme's text colour.
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = (if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .fillMaxWidth()
                .height(popularRowHeight())
                .padding(start = 16.dp, end = 4.dp)
        ) {
            Cover(coverKey, RoundedCornerShape(6.dp), Modifier.size(40.dp), imageUrl = imageUrl)
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                if (details != null) {
                    Text(
                        details,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (stream) SourceBadge(Source.Spotify(pinned = false))
            Text(
                end,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            menu()
        }
    }
}
