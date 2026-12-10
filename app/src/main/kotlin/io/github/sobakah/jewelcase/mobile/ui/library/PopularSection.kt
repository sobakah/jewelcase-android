package io.github.sobakah.jewelcase.mobile.ui.library

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.core.MatchConfidence
import io.github.sobakah.jewelcase.mobile.core.RemoteSong
import io.github.sobakah.jewelcase.mobile.library.DeezerSong
import io.github.sobakah.jewelcase.mobile.library.PopularSongs
import io.github.sobakah.jewelcase.mobile.library.db.MostPlayedRow
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.settings.PopularMode
import io.github.sobakah.jewelcase.mobile.ui.LocalSongActions
import io.github.sobakah.jewelcase.mobile.ui.SongMenu
import io.github.sobakah.jewelcase.mobile.ui.SongRef
import io.github.sobakah.jewelcase.mobile.ui.SwipeToQueue
import io.github.sobakah.jewelcase.mobile.ui.components.ItemMenu
import io.github.sobakah.jewelcase.mobile.ui.components.SourceBadge
import io.github.sobakah.jewelcase.mobile.ui.components.formatDuration
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.spotify.reason
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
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
) {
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

    val played: StateFlow<List<MostPlayedRow>> = mode
        .flatMapLatest { mode ->
            if (mode == PopularMode.Off) {
                flowOf(emptyList())
            } else {
                flow { emitAll(container.statsDao.artistMostPlayed(libraryKey, artist().name, PopularSongs.SHOWN)) }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _deezer = MutableStateFlow<List<DeezerEntry>>(emptyList())
    val deezer: StateFlow<List<DeezerEntry>> = _deezer.asStateFlow()

    init {
        scope.launch {
            combine(mode, container.settings.onlineLookups) { mode, online ->
                mode == PopularMode.WithDeezer &&
                    online == true
            }
                .distinctUntilChanged()
                .collectLatest { on -> _deezer.value = if (on) readDeezer() else emptyList() }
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
        val library = container.matcher.find(
            songs.map {
                RemoteSong(it.title, listOf(it.artist), it.album, it.durationMs.coerceAtLeast(0).toULong(), null)
            }
        )
        val found = container.popularSongs.foundBefore(songs)
        val ids = library.map { match -> match?.takeIf { it.confidence == MatchConfidence.SURE }?.trackId }
        val covers = container.library.dao.tracksById(ids.filterNotNull()).associate { it.id to it.coverKey }
        return songs.zip(ids) { song, id -> DeezerEntry(song, id, found[song.id], id?.let(covers::get)) }
    }

    /** [entry]'s song, found on Spotify first if need be (a toast when it isn't), then [then]. */
    fun find(entry: DeezerEntry, then: (QueueSong) -> Unit) {
        entry.known?.let { return then(it) }
        scope.launch {
            val stream = try {
                container.scope.async { container.popularSongs.findOnSpotify(entry.song) }.await()
            } catch (e: IOException) {
                toast(app.getString(R.string.popular_find_failed, reason(app, e)))
                return@launch
            }
            if (stream == null) {
                toast(app.getString(R.string.popular_not_found, entry.song.title))
                return@launch
            }
            _deezer.value = _deezer.value.map { if (it.song.id == entry.song.id) it.copy(stream = stream) else it }
            then(stream)
        }
    }

    private fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
}

/** A song from the play log, to play again. */
private fun MostPlayedRow.queueSong(): QueueSong? = when {
    trackId != null -> QueueSong.Library(trackId)

    spotifyUri != null -> QueueSong.Stream(
        spotifyUri,
        title,
        artist?.split(", ").orEmpty(),
        album,
        durationMs,
        imageUrl
    )

    else -> null
}

/**
 * The section's rows, after the page's head: nothing when both parts are empty. A tap on a song
 * played most plays them from there; on a Deezer song, that song (found on Spotify first if need
 * be). [connected]: Spotify is connected (Deezer's songs not in the library can't play without).
 */
fun LazyGridScope.popularSection(
    played: List<MostPlayedRow>,
    deezer: List<PopularState.DeezerEntry>,
    connected: Boolean,
    origin: String,
    onFind: (PopularState.DeezerEntry, (QueueSong) -> Unit) -> Unit
) {
    if (played.isEmpty() && deezer.isEmpty()) return
    item(key = "popular", span = { GridItemSpan(maxLineSpan) }) {
        Text(
            stringResource(R.string.popular_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() }
        )
    }
    if (played.isNotEmpty()) {
        subheading("popular-played", R.string.popular_played)
        itemsIndexed(
            played,
            key = { _, row -> "popular-played:${row.trackId ?: row.spotifyUri}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) }
        ) { i, row ->
            val player = LocalPlayer.current
            val song = row.queueSong()
            SwipeToQueue(song?.let { s -> { player.addSongsToQueue(listOf(s), origin) } }) {
                PopularRow(
                    title = row.title,
                    details = row.album,
                    coverKey = row.coverKey,
                    imageUrl = row.imageUrl,
                    stream = row.trackId == null,
                    end = pluralStringResource(R.plurals.popular_plays, row.plays, row.plays),
                    onClick = { player.playSongs(played.mapNotNull { it.queueSong() }, i, origin) }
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
    }
    if (deezer.isNotEmpty()) {
        subheading("popular-deezer", R.string.popular_deezer)
        itemsIndexed(
            deezer,
            key = { _, entry -> "popular-deezer:${entry.song.id}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) }
        ) { _, entry ->
            val player = LocalPlayer.current
            val actions = LocalSongActions.current
            val song = entry.song
            val playable = entry.libraryTrackId != null || entry.stream != null || connected
            SwipeToQueue(
                if (playable) {
                    { onFind(entry) { player.addSongsToQueue(listOf(it), origin) } }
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
                        { onFind(entry) { player.playSongs(listOf(it), origin = origin) } }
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
                            onPlayNext = { onFind(entry) { player.playNextSongs(listOf(it), origin) } },
                            onAddToQueue = { onFind(entry) { player.addSongsToQueue(listOf(it), origin) } },
                            onAddToPlaylist = actions?.let { a -> { onFind(entry) { a.addToPlaylist(listOf(it)) } } }
                        )
                    }
                }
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
    ListItem(
        leadingContent = { Cover(coverKey, RoundedCornerShape(8.dp), Modifier.size(48.dp), imageUrl = imageUrl) },
        supportingContent = details?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (stream) SourceBadge(Source.Spotify(pinned = false))
                Text(end)
                menu()
            }
        },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
